package cz.hodinky.odjezdy

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** České státní svátky a ruční přestávky v hlídání (přeskočený den, dovolená). */
object DaysOff {

    /** Název státního svátku v ČR, nebo null. Velikonoce se počítají pro každý rok. */
    fun holiday(d: LocalDate): String? {
        val fixed = when (d.monthValue * 100 + d.dayOfMonth) {
            101 -> "Nový rok"
            501 -> "Svátek práce"
            508 -> "Den vítězství"
            705 -> "Cyril a Metoděj"
            706 -> "Mistr Jan Hus"
            928 -> "Den české státnosti"
            1028 -> "Vznik Československa"
            1117 -> "Den boje za svobodu a demokracii"
            1224 -> "Štědrý den"
            1225 -> "1. svátek vánoční"
            1226 -> "2. svátek vánoční"
            else -> null
        }
        if (fixed != null) return fixed
        val easter = easterSunday(d.year)
        if (d == easter.minusDays(2)) return "Velký pátek"
        if (d == easter.plusDays(1)) return "Velikonoční pondělí"
        return null
    }

    /** Velikonoční neděle (gregoriánský kalendář, anonymní algoritmus). */
    fun easterSunday(y: Int): LocalDate {
        val a = y % 19
        val b = y / 100
        val c = y % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(y, month, day)
    }

    /** Ruční přestávka: přeskočený den a dovolená do data (včetně). */
    data class Pause(val skipDate: LocalDate? = null, val pauseUntil: LocalDate? = null) {
        fun reason(d: LocalDate): String? = when {
            skipDate == d -> "dnešek přeskočen"
            pauseUntil != null && !d.isAfter(pauseUntil) -> "pauza do ${pauseUntil.format(DM)}"
            else -> null
        }
    }

    private val DM: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M.")

    /** Aktuální ruční přestávka (načítá ji [Prefs], aby ji znal i plánovač). */
    @Volatile var pause: Pause = Pause()
}
