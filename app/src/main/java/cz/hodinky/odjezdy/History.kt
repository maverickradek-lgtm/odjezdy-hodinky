package cz.hodinky.odjezdy

import android.content.Context
import java.time.LocalDate

/** Historie hlídaných spojů: jak se skutečně jelo (pro statistiku spolehlivosti). */
object History {
    data class Ride(val date: LocalDate, val delayMin: Int, val canceled: Boolean, val live: Boolean) {
        fun encode() = "$date;$delayMin;${if (canceled) 1 else 0};${if (live) 1 else 0}"

        companion object {
            fun decode(s: String): Ride? = runCatching {
                val p = s.split(';')
                Ride(LocalDate.parse(p[0]), p[1].toInt(), p[2] == "1", p.getOrNull(3) != "0")
            }.getOrNull()
        }
    }

    data class Stats(val count: Int, val avgDelay: Double, val onTimePct: Int, val maxDelay: Int, val canceled: Int)

    /** Statistika jízd od data [since] (včetně). Včas = zpoždění do 2 min. */
    fun stats(rides: List<Ride>, since: LocalDate): Stats? {
        val r = rides.filter { !it.date.isBefore(since) }
        if (r.isEmpty()) return null
        val ran = r.filter { !it.canceled }
        return Stats(
            count = r.size,
            avgDelay = if (ran.isEmpty()) 0.0 else ran.map { it.delayMin.coerceAtLeast(0) }.average(),
            onTimePct = if (ran.isEmpty()) 0 else ran.count { it.delayMin <= 2 } * 100 / ran.size,
            maxDelay = ran.maxOfOrNull { it.delayMin } ?: 0,
            canceled = r.count { it.canceled },
        )
    }

    /** Přidá nebo nahradí záznam dne (jeden záznam na spoj a den); drží posledních 400 dní. */
    fun merge(rides: List<Ride>, ride: Ride): List<Ride> =
        (rides.filter { it.date != ride.date } + ride).sortedBy { it.date }.takeLast(400)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun load(ctx: Context, watch: Int): List<Ride> =
        (sp(ctx).getString("w$watch", "") ?: "").split('\n').mapNotNull { Ride.decode(it) }

    fun save(ctx: Context, watch: Int, ride: Ride) {
        sp(ctx).edit().putString("w$watch", merge(load(ctx, watch), ride).joinToString("\n") { it.encode() }).apply()
    }
}
