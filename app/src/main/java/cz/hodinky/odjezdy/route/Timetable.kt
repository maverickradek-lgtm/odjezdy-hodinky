package cz.hodinky.odjezdy.route

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.text.Normalizer
import java.time.LocalDate
import java.util.zip.GZIPInputStream

/**
 * Kompaktní jízdní řád PID (vytváří ho tools/build_timetable.py na GitHubu).
 * Časy jsou v minutách od půlnoci provozního dne (mohou přesáhnout 24 h).
 */
class Timetable private constructor(
    val baseDate: LocalDate,
    val days: Int,
    val generatedMs: Long,
    val groupName: Array<String>,
    val groupLat: FloatArray,
    val groupLon: FloatArray,
    val stopId: Array<String>,
    val stopGroup: IntArray,
    val stopLat: FloatArray,
    val stopLon: FloatArray,
    val stopPlatform: Array<String>,
    val stopSelfTransferSec: IntArray,
    val routeName: Array<String>,
    val routeType: IntArray,
    val routeColor: IntArray,
    val footStart: IntArray,
    val footTo: IntArray,
    val footSec: IntArray,
    val patRoute: IntArray,
    val patHeadsign: Array<String>,
    val patStops: Array<IntArray>,
    val patFlags: Array<ByteArray>,
    val patTripStart: IntArray,
    val tripId: Array<String>,
    val tripName: Array<String>,
    val tripMask: IntArray,
    /** Odjezdy: pro spoj t a pozici i je index tripTimeStart[t] + i. */
    val tripTimeStart: IntArray,
    val dep: ShortArray,
    val dwell: ByteArray,
) {
    val stopCount get() = stopId.size
    val patternCount get() = patRoute.size

    /** Pro každou zastávku: vzory, které jí projíždějí (pattern << 8 | pozice není dost – ukládáme páry). */
    val stopPatStart: IntArray
    val stopPatPattern: IntArray
    val stopPatPos: IntArray
    val groupStops: Array<IntArray>
    private val stopIndex: Map<String, Int>
    /** Vzor (sekvence zastávek), ke kterému spoj patří. */
    val tripPattern: IntArray
    private val tripIndex: Map<String, Int>
    private val groupKey: Array<String>

    init {
        val counts = IntArray(stopCount + 1)
        for (p in 0 until patternCount) for (s in patStops[p]) counts[s + 1]++
        for (i in 1..stopCount) counts[i] += counts[i - 1]
        stopPatStart = counts.copyOf()
        val fill = counts.copyOf()
        val total = counts[stopCount]
        stopPatPattern = IntArray(total)
        stopPatPos = IntArray(total)
        for (p in 0 until patternCount) {
            val st = patStops[p]
            for (i in st.indices) {
                val k = fill[st[i]]++
                stopPatPattern[k] = p
                stopPatPos[k] = i
            }
        }
        val gl = Array(groupName.size) { ArrayList<Int>() }
        for (s in 0 until stopCount) gl[stopGroup[s]].add(s)
        groupStops = Array(groupName.size) { gl[it].toIntArray() }
        stopIndex = HashMap<String, Int>(stopCount * 2).also { m -> stopId.forEachIndexed { i, s -> m[s] = i } }
        groupKey = Array(groupName.size) { normalize(groupName[it]) }
        tripPattern = IntArray(tripId.size)
        for (p in 0 until patternCount) for (t in tripRange(p)) tripPattern[t] = p
        tripIndex = HashMap<String, Int>(tripId.size * 2).also { m -> tripId.forEachIndexed { i, s -> m[s] = i } }
    }

    fun depAt(trip: Int, pos: Int): Int = dep[tripTimeStart[trip] + pos].toInt() and 0xFFFF
    fun arrAt(trip: Int, pos: Int): Int = depAt(trip, pos) - (dwell[tripTimeStart[trip] + pos].toInt() and 0xFF)
    fun runsOn(trip: Int, dayIndex: Int): Boolean = dayIndex in 0 until days && (tripMask[trip] ushr dayIndex) and 1 == 1
    fun stopByGtfsId(id: String): Int? = stopIndex[id]
    fun tripByGtfsId(id: String): Int? = tripIndex[id]
    fun groupOfName(name: String): Int? = groupName.indexOf(name).takeIf { it >= 0 }

    /** Nejbližší skupiny zastávek k poloze (do [maxM] metrů), s pěší vzdáleností. */
    fun nearestStops(lat: Double, lon: Double, maxM: Int = 800, limit: Int = 25): Map<Int, Int> {
        val res = ArrayList<Pair<Int, Double>>()
        val cosLat = Math.cos(Math.toRadians(lat))
        for (s in 0 until stopCount) {
            val dy = (stopLat[s] - lat) * 111_320.0
            val dx = (stopLon[s] - lon) * 111_320.0 * cosLat
            val d = Math.sqrt(dx * dx + dy * dy)
            if (d <= maxM) res += s to d
        }
        return res.sortedBy { it.second }.take(limit).associate { (s, d) -> s to ((d * 1.3 / 1.2 / 60).toInt() + 1) }
    }
    fun tripRange(p: Int): IntRange = patTripStart[p] until patTripStart[p + 1]

    /** Druhy dopravy ve skupině (bitová maska podle GTFS route_type). */
    fun groupModes(g: Int): Int {
        var m = 0
        for (s in groupStops[g]) for (k in stopPatStart[s] until stopPatStart[s + 1]) m = m or (1 shl routeType[patRoute[stopPatPattern[k]]].coerceIn(0, 30))
        return m
    }

    /** Vyhledá skupiny zastávek podle začátků slov (bez diakritiky). */
    fun searchGroups(query: String, limit: Int = 12): List<Int> {
        val q = normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        val res = ArrayList<Pair<Int, Int>>()
        for (g in groupKey.indices) {
            val key = groupKey[g]
            val parts = key.split(' ', ',', '.', '-', '/').filter { it.isNotEmpty() }
            if (words.all { w -> parts.any { it.startsWith(w) } }) {
                val score = (if (key.startsWith(q)) 0 else 100) + key.length
                res += g to score
            }
        }
        return res.sortedBy { it.second }.take(limit).map { it.first }
    }

    companion object {
        fun normalize(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

        fun read(input: InputStream): Timetable {
            val d = DataInputStream(BufferedInputStream(GZIPInputStream(input, 1 shl 16), 1 shl 16))
            val magic = ByteArray(4).also { d.readFully(it) }
            require(String(magic) == "PIDT") { "Neplatný soubor jízdního řádu" }
            val ver = d.readUnsignedShort()
            require(ver == 1) { "Nepodporovaná verze jízdního řádu $ver" }
            val bd = d.readInt()
            val base = LocalDate.of(bd / 10000, bd / 100 % 100, bd % 100)
            val days = d.readUnsignedByte()
            val gen = d.readLong()

            val g = d.readInt()
            val gName = Array(g) { "" }; val gLat = FloatArray(g); val gLon = FloatArray(g)
            for (i in 0 until g) { gName[i] = d.readUTF(); gLat[i] = d.readFloat(); gLon[i] = d.readFloat() }

            val s = d.readInt()
            val sId = Array(s) { "" }; val sGroup = IntArray(s); val sLat = FloatArray(s); val sLon = FloatArray(s)
            val sPlat = Array(s) { "" }; val sTr = IntArray(s)
            for (i in 0 until s) {
                sId[i] = d.readUTF(); sGroup[i] = d.readInt(); sLat[i] = d.readFloat(); sLon[i] = d.readFloat()
                sPlat[i] = d.readUTF(); sTr[i] = d.readUnsignedShort()
            }

            val r = d.readInt()
            val rName = Array(r) { "" }; val rType = IntArray(r); val rColor = IntArray(r)
            for (i in 0 until r) { rName[i] = d.readUTF(); rType[i] = d.readUnsignedByte(); rColor[i] = d.readInt() }

            val fStart = IntArray(s + 1)
            val fTo = ArrayList<Int>(); val fSec = ArrayList<Int>()
            for (i in 0 until s) {
                val n = d.readUnsignedShort()
                repeat(n) { fTo += d.readInt(); fSec += d.readUnsignedShort() }
                fStart[i + 1] = fTo.size
            }

            val p = d.readInt()
            val pRoute = IntArray(p); val pHead = Array(p) { "" }
            val pStops = arrayOfNulls<IntArray>(p); val pFlags = arrayOfNulls<ByteArray>(p)
            val pTripStart = IntArray(p + 1)
            val tId = ArrayList<String>(100_000); val tName = ArrayList<String>(100_000)
            val tMask = IntList(); val tStart = IntList()
            var dep = ShortArray(2_000_000); var dwell = ByteArray(2_000_000); var used = 0
            for (i in 0 until p) {
                pRoute[i] = d.readInt(); pHead[i] = d.readUTF()
                val n = d.readUnsignedShort()
                pStops[i] = IntArray(n) { d.readInt() }
                pFlags[i] = ByteArray(n).also { d.readFully(it) }
                val t = d.readInt()
                pTripStart[i] = tId.size
                repeat(t) {
                    tId += d.readUTF(); tName += d.readUTF(); tMask.add(d.readInt()); tStart.add(used)
                    if (used + n > dep.size) { dep = dep.copyOf(dep.size * 2); dwell = dwell.copyOf(dwell.size * 2) }
                    for (k in 0 until n) dep[used + k] = d.readUnsignedShort().toShort()
                    d.readFully(dwell, used, n)
                    used += n
                }
            }
            pTripStart[p] = tId.size
            @Suppress("UNCHECKED_CAST")
            return Timetable(
                base, days, gen, gName, gLat, gLon, sId, sGroup, sLat, sLon, sPlat, sTr, rName, rType, rColor,
                fStart, fTo.toIntArray(), fSec.toIntArray(), pRoute, pHead, pStops as Array<IntArray>, pFlags as Array<ByteArray>,
                pTripStart, tId.toTypedArray(), tName.toTypedArray(), tMask.toArray(), tStart.toArray(), dep, dwell,
            )
        }
    }
}

internal class IntList {
    private var a = IntArray(1024); var size = 0
    fun add(v: Int) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
    fun toArray() = a.copyOf(size)
}
