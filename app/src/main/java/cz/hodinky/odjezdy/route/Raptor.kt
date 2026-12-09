package cz.hodinky.odjezdy.route

import java.time.LocalDate

/** Úsek cesty. Časy v minutách od půlnoci dne hledání. */
sealed class Leg {
    abstract val dep: Int
    abstract val arr: Int

    data class Ride(
        val pattern: Int, val trip: Int, val dayShift: Int,
        val fromPos: Int, val toPos: Int,
        override val dep: Int, override val arr: Int,
    ) : Leg()

    data class Walk(val fromStop: Int, val toStop: Int, override val dep: Int, override val arr: Int) : Leg()
}

data class Journey(val date: LocalDate, val legs: List<Leg>) {
    val dep get() = legs.first().dep
    val arr get() = legs.last().arr
    val rides get() = legs.filterIsInstance<Leg.Ride>()
    val transfers get() = (rides.size - 1).coerceAtLeast(0)
}

/** Místo, odkud/kam se hledá: zastávky a pěší čas k nim (v minutách). */
data class Place(val stops: Map<Int, Int>)

/**
 * Vyhledávání spojení algoritmem RAPTOR (Delling a kol., 2012) nad [Timetable].
 * Hledá nejdřívější příjezd pro 0–[MAX_RIDES]-1 přestupů a vrací Paretovsky optimální spojení.
 */
class Raptor(private val tt: Timetable) {

    companion object {
        const val MAX_RIDES = 6
        private const val INF = Int.MAX_VALUE / 4
        private const val K_NONE = 0
        private const val K_ORIGIN = 1
        private const val K_RIDE = 2
        private const val K_WALK = 3
    }

    private val n = tt.stopCount
    // Příjezd do zastávky v kole k (po k jízdách), a jak jsme se tam dostali.
    private val arr = Array(MAX_RIDES + 1) { IntArray(n) }
    private val kind = Array(MAX_RIDES + 1) { ByteArray(n) }
    private val pPat = Array(MAX_RIDES + 1) { IntArray(n) }
    private val pTrip = Array(MAX_RIDES + 1) { IntArray(n) }
    private val pShift = Array(MAX_RIDES + 1) { IntArray(n) }
    private val pFrom = Array(MAX_RIDES + 1) { IntArray(n) } // pozice nástupu, nebo výchozí zastávka chůze
    private val pTo = Array(MAX_RIDES + 1) { IntArray(n) }
    private val best = IntArray(n)
    private val marked = BooleanArray(n)
    private val patMarkedPos = IntArray(tt.patternCount)

    /** Několik po sobě jdoucích spojení od času [fromMin] (minuty od půlnoci dne [date]). */
    fun search(origin: Place, target: Place, date: LocalDate, fromMin: Int, count: Int = 5): List<Journey> {
        val found = ArrayList<Journey>()
        var t = fromMin
        repeat(count * 2) {
            if (found.size >= count * 2 || t > fromMin + 24 * 60) return@repeat
            val res = once(origin, target, date, t)
            if (res.isEmpty()) return@repeat
            found += res
            t = res.minOf { it.dep } + 1
        }
        // Odstraň spojení, která jsou horší ve všem (dřívější/stejný odjezd, pozdější/stejný příjezd, víc přestupů).
        val uniq = found.distinctBy { j -> j.legs.map { if (it is Leg.Ride) "${it.trip}@${it.fromPos}-${it.toPos}" else "w" } }
        val kept = uniq.filter { a ->
            uniq.none { b ->
                b !== a && b.dep >= a.dep && b.arr <= a.arr && b.transfers <= a.transfers &&
                    (b.dep > a.dep || b.arr < a.arr || b.transfers < a.transfers)
            }
        }
        // Zbytečné přestupy: spojení s víc přestupy, které přijede jen o pár minut dřív než podobné s méně přestupy.
        val sane = kept.filter { a ->
            kept.none { b ->
                b.transfers < a.transfers && b.arr <= a.arr + 5 && kotlin.math.abs(b.dep - a.dep) <= 15
            }
        }
        return sane.sortedWith(compareBy({ it.dep }, { it.arr })).take(count)
    }

    /** Jedno spuštění RAPTORu: Paretova množina (příjezd × počet přestupů) pro odjezd od [t0]. */
    fun once(origin: Place, target: Place, date: LocalDate, t0: Int): List<Journey> {
        val day = (date.toEpochDay() - tt.baseDate.toEpochDay()).toInt()
        for (k in 0..MAX_RIDES) { arr[k].fill(INF); kind[k].fill(K_NONE.toByte()) }
        best.fill(INF)
        marked.fill(false)
        for ((s, walk) in origin.stops) {
            val t = t0 + walk
            if (t < arr[0][s]) {
                arr[0][s] = t; best[s] = t; kind[0][s] = K_ORIGIN.toByte(); marked[s] = true
            }
        }
        var targetBest = INF
        val results = ArrayList<Journey>()

        for (k in 1..MAX_RIDES) {
            // 1) Vzory projíždějící označenými zastávkami (nejranější pozice).
            patMarkedPos.fill(Int.MAX_VALUE)
            var any = false
            for (s in 0 until n) {
                if (!marked[s]) continue
                marked[s] = false
                for (i in tt.stopPatStart[s] until tt.stopPatStart[s + 1]) {
                    val p = tt.stopPatPattern[i]
                    val pos = tt.stopPatPos[i]
                    if (pos < patMarkedPos[p]) { patMarkedPos[p] = pos; any = true }
                }
            }
            if (!any) break
            val prev = arr[k - 1]
            val cur = arr[k]
            // 2) Projetí vzorů.
            for (p in 0 until tt.patternCount) {
                val start = patMarkedPos[p]
                if (start == Int.MAX_VALUE) continue
                val stops = tt.patStops[p]
                val flags = tt.patFlags[p]
                var trip = -1; var shift = 0; var boardPos = -1
                for (i in start until stops.size) {
                    val s = stops[i]
                    // Vystoupit?
                    if (trip >= 0 && (flags[i].toInt() and 2) == 0) {
                        val a = tt.arrAt(trip, i) + shift
                        if (a < best[s] && a < targetBest) {
                            cur[s] = a; best[s] = a; marked[s] = true
                            kind[k][s] = K_RIDE.toByte(); pPat[k][s] = p; pTrip[k][s] = trip; pShift[k][s] = shift
                            pFrom[k][s] = boardPos; pTo[k][s] = i
                        }
                    }
                    // Nastoupit na dřívější spoj?
                    if ((flags[i].toInt() and 1) == 0 && prev[s] < INF) {
                        val ready = prev[s] + readyDelay(k - 1, s)
                        if (trip < 0 || ready <= tt.depAt(trip, i) + shift) {
                            val (nt, ns) = earliestTrip(p, i, ready, day)
                            if (nt >= 0 && (trip < 0 || tt.depAt(nt, i) + ns < tt.depAt(trip, i) + shift)) {
                                trip = nt; shift = ns; boardPos = i
                            }
                        }
                    }
                }
            }
            // 3) Pěší přesuny z nově dosažených zastávek.
            val newly = ArrayList<Int>()
            for (s in 0 until n) if (marked[s] && kind[k][s] == K_RIDE.toByte()) newly += s
            for (s in newly) {
                if (kind[k][s] != K_RIDE.toByte()) continue
                for (f in tt.footStart[s] until tt.footStart[s + 1]) {
                    val to = tt.footTo[f]
                    val a = cur[s] + (tt.footSec[f] + 59) / 60
                    if (a < best[to] && a < targetBest) {
                        cur[to] = a; best[to] = a; marked[to] = true
                        kind[k][to] = K_WALK.toByte(); pFrom[k][to] = s
                    }
                }
            }
            // 4) Cíl.
            var bestHere = INF; var bestStop = -1
            for ((s, walk) in target.stops) {
                if (kind[k][s] == K_NONE.toByte()) continue
                val a = cur[s] + walk
                if (a < bestHere) { bestHere = a; bestStop = s }
            }
            if (bestStop >= 0 && bestHere < targetBest) {
                targetBest = bestHere
                results += build(k, bestStop, date, target.stops[bestStop] ?: 0, origin)
            }
        }
        return results
    }

    /** Čas potřebný k přestupu v zastávce, kam jsme přijeli v kole k. */
    private fun readyDelay(k: Int, s: Int): Int = when (kind[k][s].toInt()) {
        K_RIDE -> (tt.stopSelfTransferSec[s] + 59) / 60
        else -> 0
    }

    /** Nejdřívější spoj vzoru [p], který odjíždí z pozice [pos] v čase ≥ [t]. Vrací (spoj, posun minut). */
    private fun earliestTrip(p: Int, pos: Int, t: Int, day: Int): Pair<Int, Int> {
        var bestTrip = -1; var bestShift = 0; var bestDep = INF
        // Dnešní spoje, včerejší po půlnoci a zítřejší brzy ráno.
        for (sh in intArrayOf(0, -1440, 1440)) {
            val dd = day + sh / 1440
            if (dd < 0 || dd >= tt.days) continue
            val range = tt.tripRange(p)
            // Spoje ve vzoru jsou seřazené podle odjezdu (nepředjíždějí se) – binární hledání.
            var lo = range.first; var hi = range.last + 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (tt.depAt(mid, pos) + sh < t) lo = mid + 1 else hi = mid
            }
            for (tr in lo..range.last) {
                val d = tt.depAt(tr, pos) + sh
                if (d >= bestDep) break
                if (tt.runsOn(tr, dd)) { bestTrip = tr; bestShift = sh; bestDep = d; break }
            }
        }
        return bestTrip to bestShift
    }

    private fun build(kEnd: Int, stopEnd: Int, date: LocalDate, finalWalk: Int, origin: Place): Journey {
        val legs = ArrayList<Leg>()
        var k = kEnd; var s = stopEnd
        while (true) {
            when (kind[k][s].toInt()) {
                K_RIDE -> {
                    val p = pPat[k][s]; val tr = pTrip[k][s]; val sh = pShift[k][s]
                    val from = pFrom[k][s]; val to = pTo[k][s]
                    legs += Leg.Ride(p, tr, sh, from, to, tt.depAt(tr, from) + sh, tt.arrAt(tr, to) + sh)
                    s = tt.patStops[p][from]; k -= 1
                }
                K_WALK -> {
                    val from = pFrom[k][s]
                    legs += Leg.Walk(from, s, arr[k][from], arr[k][s])
                    s = from
                }
                else -> break
            }
        }
        legs.reverse()
        val first = legs.firstOrNull()
        val startStop = when (first) { is Leg.Ride -> tt.patStops[first.pattern][first.fromPos]; is Leg.Walk -> first.fromStop; null -> -1 }
        val walk0 = origin.stops[startStop] ?: 0
        if (walk0 > 0 && first != null) legs.add(0, Leg.Walk(-1, startStop, first.dep - walk0, first.dep))
        if (finalWalk > 0 && legs.isNotEmpty()) legs += Leg.Walk(stopEnd, -1, legs.last().arr, legs.last().arr + finalWalk)
        return Journey(date, legs)
    }
}
