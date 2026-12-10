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
    /** Pracovní dny (Po–Pá). */
    val weekdaysOnly: Boolean = true,
    val toleranceMin: Int = 15,
) {
    companion object {
        val ZONE: ZoneId = ZoneId.of("Europe/Prague")
        val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")
        const val COUNT = 2

        /**
         * Doplňková kontrola „jede přes / do“ podle jízdního řádu (nastavuje [CommuteTrains]):
         * vrací true, když spoj po této zastávce staví ve stanici, jejíž název obsahuje dané slovo.
         */
        @Volatile var via: ((GolemioClient.Departure, String) -> Boolean)? = null

        fun defaults(index: Int): CommuteWatch = when (index) {
            0 -> CommuteWatch(
                0, true, "Ráno do Prahy", listOf("U1863Z301"), LocalTime.of(6, 25),
                listOf("S9"), "Praha", "", 30,
            )
            else -> CommuteWatch(
                1, true, "Odpoledne domů", listOf("U142Z301"), LocalTime.of(16, 51),
                listOf("S9"), "", "Praha,Strančice", 30,
            )
        }

        fun parseTime(s: String): LocalTime? = try {
            LocalTime.parse(s.trim().let { if (it.length == 4) "0$it" else it })
        } catch (e: Exception) { null }
    }

    private fun words(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun isActiveDay(date: ZonedDateTime): Boolean =
        !weekdaysOnly || (date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY)

    /** Plánovaný čas tohoto spoje pro daný den. */
    fun targetOn(day: ZonedDateTime): ZonedDateTime =
        day.withZoneSameInstant(ZONE).with(time).withSecond(0).withNano(0)

    fun matches(d: GolemioClient.Departure): Boolean {
        if (d.routeType != 2) return false
        if (lines.isNotEmpty() && lines.none { it.equals(d.line, ignoreCase = true) }) return false
        val incl = words(headsignInclude)
        val excl = words(headsignExclude)
        if (incl.isNotEmpty() && incl.none { w -> d.headsign.contains(w, ignoreCase = true) || via?.invoke(d, w) == true }) return false
        if (excl.any { d.headsign.contains(it, ignoreCase = true) }) return false
        return true
    }
}
