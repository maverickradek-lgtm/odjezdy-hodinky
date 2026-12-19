package cz.hodinky.odjezdy

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Sledovaný vlak (např. ranní 6:25 z Mirošovic do Prahy).
 * Vlak se hledá podle zastávky, linky, směru a NEJBLIŽŠÍHO plánovaného času k [time] (± [toleranceMin]),
 * takže přežije i drobnou změnu jízdního řádu.
 */
data class CommuteWatch(
    val index: Int,
    val enabled: Boolean,
    val label: String,
    /** GTFS id nástupišť, čárkou oddělená (Mirošovice u Prahy = U1863Z301, Praha hl. n. = U142Z301). */
    val stopIds: List<String>,
    val time: LocalTime,
    /** Povolené linky, např. ["S9"]; prázdné = všechny vlaky. */
    val lines: List<String>,
    /** Cílová stanice (headsign) musí obsahovat (prázdné = nekontroluje se). */
    val headsignInclude: String,
    /** Cílová stanice nesmí obsahovat žádné z čárkou oddělených slov (např. „Praha,Strančice“ –
     *  vlaky končící ve Strančicích do Mirošovic nedojedou). */
    val headsignExclude: String,
    /** Kolik minut před odjezdem začít hlídat. */
    val leadMin: Int,
    /** Dny v týdnu, kdy se hlídá (výchozí Po–Pá). */
    val days: Set<DayOfWeek> = WORKDAYS,
    val toleranceMin: Int = 15,
    /** Název zastávky pro zobrazení (doplní se při výběru ze seznamu). */
    val stopName: String = "",
    /** Ve státní svátek nehlídat. */
    val skipHolidays: Boolean = true,
    /** Kolik minut trvá cesta na zastávku (0 = nepočítat čas odchodu). */
    val walkMin: Int = 0,
    /** Přestup: navazující hlídaný spoj (-1 = žádný), plánovaný příjezd na přestup a čas na přestup. */
    val nextWatch: Int = -1,
    val arrTime: LocalTime? = null,
    val transferMin: Int = 0,
) {
    val chained: Boolean get() = nextWatch >= 0 && arrTime != null

    companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
        val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")
        val WORKDAYS: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        val DAY_SHORT = listOf("Po", "Út", "St", "Čt", "Pá", "So", "Ne")

        /** „Po–Pá“, „Po, St, Pá“, „denně“… */
        fun daysText(days: Set<DayOfWeek>): String {
            if (days.isEmpty()) return "žádný den"
            if (days.size == 7) return "denně"
            if (days == WORKDAYS) return "Po–Pá"
            if (days == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) return "So–Ne"
            return DayOfWeek.values().filter { it in days }.joinToString(", ") { DAY_SHORT[it.value - 1] }
        }

        /**
         * Doplňková kontrola „jede přes / do“ podle jízdního řádu (nastavuje [CommuteTrains]):
         * vrací true, když spoj po této zastávce staví ve stanici, jejíž název obsahuje dané slovo.
         */
        @Volatile var via: ((GolemioClient.Departure, String) -> Boolean)? = null

        /** Výchozí hodnoty nového spoje (prázdný, k vyplnění). */
        fun defaults(index: Int): CommuteWatch =
            CommuteWatch(index, true, "Spoj ${index + 1}", emptyList(), LocalTime.of(7, 0), emptyList(), "", "", 30)

        /** Vzorový spoj pro první spuštění: vypnutý, jen ukazuje, jak nastavení vypadá. */
        fun sample(index: Int): CommuteWatch = CommuteWatch(
            index, false, "Vzor: ráno do práce", listOf("U142Z301"), LocalTime.of(7, 30),
            emptyList(), "", "", 30, stopName = "Praha hl.n.",
        )

        /**
         * Výchozí hodnoty verzí do 1.37 (ranní a odpolední S9 Mirošovice ↔ Praha).
         * Používají se jen jednou, při převodu nastavení starších instalací – nikdy pro nové uživatele.
         */
        fun legacyDefaults(index: Int): CommuteWatch = when (index) {
            0 -> CommuteWatch(
                0, true, "Ráno do Prahy", listOf("U1863Z301"), LocalTime.of(6, 25),
                listOf("S9"), "Praha", "", 30, stopName = "Mirošovice u Prahy",
            )
            1 -> CommuteWatch(
                1, true, "Odpoledne domů", listOf("U142Z301"), LocalTime.of(16, 51),
                listOf("S9"), "", "Praha,Strančice", 30, stopName = "Praha hl.n.",
            )
            else -> defaults(index)
        }

        fun parseTime(s: String): LocalTime? = try {
            LocalTime.parse(s.trim().let { if (it.length == 4) "0$it" else it })
        } catch (e: Exception) { null }
    }

    private fun words(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun isActiveDay(date: ZonedDateTime): Boolean =
        date.dayOfWeek in days && offReason(date) == null

    /** Proč se v tento den nehlídá (svátek, přeskočeno, pauza), nebo null. Dny v týdnu neřeší. */
    fun offReason(date: ZonedDateTime): String? {
        val d = date.withZoneSameInstant(ZONE).toLocalDate()
        DaysOff.pause.reason(d)?.let { return it }
        if (skipHolidays) DaysOff.holiday(d)?.let { return "svátek – $it" }
        return null
    }

    /** Plánovaný čas tohoto spoje pro daný den. */
    fun targetOn(day: ZonedDateTime): ZonedDateTime =
        day.withZoneSameInstant(ZONE).with(time).withSecond(0).withNano(0)

    fun matches(d: GolemioClient.Departure): Boolean {
        // Bez zadané linky se hlídají jen vlaky; se zadanou linkou cokoli (bus, tramvaj…).
        if (lines.isEmpty() && d.routeType != 2) return false
        if (lines.isNotEmpty() && lines.none { it.equals(d.line, ignoreCase = true) }) return false
        val incl = words(headsignInclude)
        val excl = words(headsignExclude)
        if (incl.isNotEmpty() && incl.none { w -> d.headsign.contains(w, ignoreCase = true) || via?.invoke(d, w) == true }) return false
        if (excl.any { d.headsign.contains(it, ignoreCase = true) }) return false
        return true
    }
}
