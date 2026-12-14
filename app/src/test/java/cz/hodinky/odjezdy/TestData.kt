package cz.hodinky.odjezdy

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Pomocné funkce pro testy: časy v Praze a vlaky jako z Golemia. */
object TestData {
    /** Pondělí 14. 12. 2026 (pracovní den). */
    val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)

    fun at(h: Int, m: Int, day: LocalDate = MONDAY): ZonedDateTime =
        ZonedDateTime.of(day, LocalTime.of(h, m), CommuteWatch.ZONE)

    fun ms(h: Int, m: Int, day: LocalDate = MONDAY): Long = at(h, m, day).toInstant().toEpochMilli()

    fun train(
        schedH: Int, schedM: Int,
        delay: Int? = 0,
        headsign: String = "Benešov u Prahy",
        line: String = "S9",
        platform: String? = "5",
        canceled: Boolean = false,
        routeType: Int = 2,
        estimateNote: String? = null,
    ): GolemioClient.Departure {
        val sched = ms(schedH, schedM)
        return GolemioClient.Departure(
            line = line, routeType = routeType, headsign = headsign, stopId = "U142Z301",
            platform = platform, timeMs = sched + (delay ?: 0) * 60_000L, delayMin = delay,
            scheduledMs = sched, tripName = "Os 2555", canceled = canceled, estimateNote = estimateNote,
        )
    }

    fun resource(name: String): String =
        TestData::class.java.classLoader!!.getResourceAsStream(name)!!.bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** Radkovy dva výchozí spoje. */
    val morning = CommuteWatch.legacyDefaults(0)
    val afternoon = CommuteWatch.legacyDefaults(1)
}
