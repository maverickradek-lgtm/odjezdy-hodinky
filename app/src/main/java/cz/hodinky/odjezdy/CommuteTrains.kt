package cz.hodinky.odjezdy

import android.content.Context
import cz.hodinky.odjezdy.route.Live
import cz.hodinky.odjezdy.route.Timetable
import cz.hodinky.odjezdy.route.TimetableStore
import java.time.Instant

/**
 * Sledovaný vlak podle jízdního řádu PID a živé polohy – nezávisle na tabuli odjezdů
 * (ta vlak ukáže často až na poslední chvíli, nebo vůbec, když filtr neodpovídá cílové stanici).
 */
object CommuteTrains {

    /** Načte jízdní řád (stáhne, je-li třeba) a zapne kontrolu „jede přes“. Volat mimo hlavní vlákno. */
    fun ensure(ctx: Context): Timetable? {
        val tt = runCatching { TimetableStore.get(ctx) }.getOrNull() ?: TimetableStore.loadedOrNull()
        if (tt != null) CommuteWatch.via = { d, word -> stopsAfter(tt, d, word) }
        return tt
    }

    private fun stopsAfter(tt: Timetable, d: GolemioClient.Departure, word: String): Boolean {
        val trip = d.tripId?.let { tt.tripByGtfsId(it) } ?: return false
        val stops = tt.patStops[tt.tripPattern[trip]]
        val here = tt.stopByGtfsId(d.stopId)?.let { stops.indexOf(it) } ?: -1
        val w = Timetable.normalize(word.trim())
        for (i in (here + 1).coerceAtLeast(0) until stops.size) {
            if ((tt.patFlags[tt.tripPattern[trip]][i].toInt() and 2) != 0) continue
            if (Timetable.normalize(tt.groupName[tt.stopGroup[stops[i]]]).contains(w)) return true
        }
        return false
    }

    /**
     * Najde sledovaný vlak v jízdním řádu a doplní živé zpoždění z polohy vlaku.
     * Vrací odjezd ve stejném tvaru jako tabule Golemia (bez nástupiště).
     */
    fun fromTimetable(ctx: Context, apiKey: String, watch: CommuteWatch, targetMs: Long): GolemioClient.Departure? {
        val tt = ensure(ctx) ?: return null
        val targetDay = Instant.ofEpochMilli(targetMs).atZone(CommuteWatch.ZONE).toLocalDate()
        val day = (targetDay.toEpochDay() - tt.baseDate.toEpochDay()).toInt()
        val midnight = targetDay.atStartOfDay(CommuteWatch.ZONE).toInstant().toEpochMilli()
        val candidates = ArrayList<GolemioClient.Departure>()
        for (sid in watch.stopIds) {
            val s = tt.stopByGtfsId(sid) ?: continue
            for (k in tt.stopPatStart[s] until tt.stopPatStart[s + 1]) {
                val p = tt.stopPatPattern[k]
                val pos = tt.stopPatPos[k]
                if ((tt.patFlags[p][pos].toInt() and 1) != 0) continue
                val route = tt.patRoute[p]
                for (t in tt.tripRange(p)) {
                    if (!tt.runsOn(t, day)) continue
                    val schedMs = midnight + tt.depAt(t, pos) * 60_000L
                    if (Math.abs(schedMs - targetMs) > watch.toleranceMin * 60_000L) continue
                    val d = GolemioClient.Departure(
                        line = tt.routeName[route], routeType = tt.routeType[route], headsign = tt.patHeadsign[p],
                        stopId = sid, platform = null, timeMs = schedMs, delayMin = null, scheduledMs = schedMs,
                        tripName = tt.tripName[t].ifBlank { null }, delayKnown = false, canceled = false, tripId = tt.tripId[t],
                    )
                    if (watch.matches(d)) candidates += d
                }
            }
        }
        val best = candidates.minByOrNull { Math.abs(it.scheduledMs - targetMs) } ?: return null
        if (apiKey.isBlank()) return best
        val live = runCatching { Live.trip(apiKey, best.tripId!!) }.getOrNull() ?: return best
        val delayMin = live.delaySec?.let { Math.round(it / 60.0).toInt() }
        return if (live.canceled) best.copy(canceled = true)
        else if (live.tracking && delayMin != null) best.copy(delayMin = delayMin, delayKnown = true, timeMs = best.scheduledMs + delayMin * 60_000L)
        else best
    }

    /** Doplní tabuli o sledovaný vlak z jízdního řádu, když na ní (zatím) není. */
    fun withWatched(ctx: Context, apiKey: String, watch: CommuteWatch, targetMs: Long, board: GolemioClient.Board): GolemioClient.Board {
        ensure(ctx)
        if (CommuteFormatter.pick(watch, targetMs, board.departures) != null) return board
        val d = runCatching { fromTimetable(ctx, apiKey, watch, targetMs) }.getOrNull() ?: return board
        return board.copy(departures = board.departures + d)
    }
}
