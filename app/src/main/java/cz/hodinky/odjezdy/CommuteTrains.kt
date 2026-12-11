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

    /**
     * Doplní tabuli o sledovaný vlak z jízdního řádu, když na ní (zatím) není, a když vlak ještě nejede,
     * odhadne zpoždění podle soupravy, která do výchozí stanice přijíždí (obrat).
     */
    fun withWatched(ctx: Context, apiKey: String, watch: CommuteWatch, targetMs: Long, board: GolemioClient.Board): GolemioClient.Board {
        val tt = ensure(ctx)
        var deps = board.departures
        var picked = CommuteFormatter.pick(watch, targetMs, deps)
        if (picked == null) {
            val d = runCatching { fromTimetable(ctx, apiKey, watch, targetMs) }.getOrNull() ?: return board
            deps = deps + d
            picked = d
        }
        val pk: GolemioClient.Departure = picked
        if (tt != null && !pk.delayKnown && !pk.canceled && apiKey.isNotBlank()) {
            val est = runCatching { inboundEstimate(tt, apiKey, pk) }.getOrNull()
            if (est != null) deps = deps.map { if (it === pk) est else it }
        }
        return board.copy(departures = deps)
    }

    /** Minimální čas na obrat soupravy (min). */
    private const val TURN_MIN = 4

    /**
     * Vlak začíná ve sledované stanici a ještě nejede: najdi spoj stejné linky, který do stanice
     * přijíždí z cílové stanice našeho vlaku (souprava se obrací), a jeho zpoždění promítni do odjezdu.
     */
    private fun inboundEstimate(tt: Timetable, apiKey: String, d: GolemioClient.Departure): GolemioClient.Departure? {
        val trip = d.tripId?.let { tt.tripByGtfsId(it) } ?: return null
        val p = tt.tripPattern[trip]
        val stops = tt.patStops[p]
        val here = tt.stopByGtfsId(d.stopId) ?: return null
        val pos = stops.indexOf(here)
        if (pos != 0) return null // vlak sem přijíždí odjinud – zpoždění ukáže jeho vlastní poloha
        val depMin = tt.depAt(trip, 0)
        val day = (Instant.ofEpochMilli(d.scheduledMs).atZone(CommuteWatch.ZONE).toLocalDate().toEpochDay() - tt.baseDate.toEpochDay()).toInt()
        val endGroup = tt.stopGroup[stops.last()]
        val route = tt.patRoute[p]
        var best = -1; var bestArr = -1; var bestScore = Int.MAX_VALUE
        for (k in tt.stopPatStart[here] until tt.stopPatStart[here + 1]) {
            val q = tt.stopPatPattern[k]
            val qs = tt.patStops[q]
            if (tt.stopPatPos[k] != qs.lastIndex) continue // jen spoje, které tu končí
            if (tt.routeType[tt.patRoute[q]] != 2) continue
            for (t in tt.tripRange(q)) {
                if (!tt.runsOn(t, day)) continue
                val arr = tt.arrAt(t, qs.lastIndex)
                val gap = depMin - arr
                if (gap < TURN_MIN || gap > 45) continue
                // Přednost: stejná linka a souprava přijíždí z cílové stanice našeho vlaku.
                val score = gap + (if (tt.patRoute[q] == route) 0 else 100) + (if (tt.stopGroup[qs[0]] == endGroup) 0 else 50)
                if (score < bestScore) { bestScore = score; best = t; bestArr = arr }
            }
        }
        if (best < 0) return null
        val live = Live.trip(apiKey, tt.tripId[best]) ?: return null
        if (!live.tracking || live.delaySec == null) return null
        val inDelay = Math.round(live.delaySec / 60.0).toInt().coerceAtLeast(0)
        val projected = (bestArr + inDelay + TURN_MIN - depMin).coerceAtLeast(0)
        val q = tt.tripPattern[best]
        val from = tt.groupName[tt.stopGroup[tt.patStops[q][0]]]
        val name = tt.tripName[best].ifBlank { tt.routeName[tt.patRoute[q]] }
        val note = "Souprava $name z $from přijede " + (if (inDelay >= 1) "${hmm(bestArr + inDelay)} (+$inDelay min)" else "včas (${hmm(bestArr)})")
        return d.copy(delayMin = projected, timeMs = d.scheduledMs + projected * 60_000L, estimateNote = note)
    }

    private fun hmm(m: Int) = "%d:%02d".format(Math.floorMod(m, 1440) / 60, Math.floorMod(m, 60))
}
