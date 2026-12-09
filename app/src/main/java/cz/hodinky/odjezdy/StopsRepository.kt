package cz.hodinky.odjezdy

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Seznam zastávek PID z otevřených dat (https://data.pid.cz/stops/json/stops.json, CC BY).
 * Stáhne se jednou, uloží zjednodušeně do telefonu a nejbližší zastávky se počítají offline.
 */
object StopsRepository {
    private const val STOPS_URL = "https://data.pid.cz/stops/json/stops.json"
    private const val FILE_NAME = "stops_compact.tsv"
    private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

    data class Platform(val group: String, val lat: Double, val lon: Double, val ids: List<String>)
    data class NearbyStop(val name: String, val distance: Int, val ids: List<String>)

    @Volatile private var cache: List<Platform>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun isDownloaded(ctx: Context) = file(ctx).exists()

    fun isStale(ctx: Context): Boolean {
        val f = file(ctx)
        return !f.exists() || System.currentTimeMillis() - f.lastModified() > MAX_AGE_MS
    }

    /** Stáhne a převede seznam zastávek. Vrací počet nástupišť. Volat mimo hlavní vlákno. */
    fun download(ctx: Context): Int {
        val conn = URL(STOPS_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        try {
            if (conn.responseCode != 200) throw RuntimeException("Seznam zastávek: HTTP ${conn.responseCode}")
            val tmp = File(ctx.filesDir, "$FILE_NAME.tmp")
            val count = conn.inputStream.use { convert(it, tmp) }
            if (count == 0) throw RuntimeException("Seznam zastávek je prázdný")
            tmp.renameTo(file(ctx))
            cache = null
            return count
        } finally {
            conn.disconnect()
        }
    }

    /** Převede stops.json na zjednodušený TSV soubor. Vrací počet nástupišť. */
    fun convert(input: InputStream, outFile: File): Int {
        var count = 0
        outFile.bufferedWriter().use { out ->
            JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() == "stopGroups") {
                        r.beginArray()
                        while (r.hasNext()) count += readGroup(r, out)
                        r.endArray()
                    } else r.skipValue()
                }
                r.endObject()
            }
        }
        return count
    }

    private fun readGroup(r: JsonReader, out: java.io.Writer): Int {
        var name = ""
        val plats = mutableListOf<Platform>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "name" -> name = r.stringOrNull() ?: ""
                "stops" -> {
                    r.beginArray()
                    while (r.hasNext()) readStop(r)?.let { plats += it }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (name.isBlank()) return 0
        for (p in plats) {
            out.write(name.replace('\t', ' '))
            out.write("\t${p.lat}\t${p.lon}\t${p.ids.joinToString(",")}\n")
        }
        return plats.size
    }

    private fun readStop(r: JsonReader): Platform? {
        var lat = Double.NaN
        var lon = Double.NaN
        val ids = mutableListOf<String>()
        var lineCount = -1
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "lat" -> lat = r.doubleOrNaN()
                "lon" -> lon = r.doubleOrNaN()
                "gtfsIds" -> {
                    if (r.peek() == JsonToken.NULL) r.nextNull() else {
                        r.beginArray()
                        while (r.hasNext()) r.stringOrNull()?.let { ids += it }
                        r.endArray()
                    }
                }
                "lines" -> {
                    if (r.peek() == JsonToken.NULL) r.nextNull() else {
                        lineCount = 0
                        r.beginArray()
                        while (r.hasNext()) { r.skipValue(); lineCount++ }
                        r.endArray()
                    }
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        // Vynecháme vstupy do metra apod. (bez GTFS id) a nástupiště, kde nic nejezdí.
        if (ids.isEmpty() || lat.isNaN() || lon.isNaN() || lineCount == 0) return null
        return Platform("", lat, lon, ids)
    }

    private fun JsonReader.stringOrNull(): String? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()

    private fun JsonReader.doubleOrNaN(): Double =
        if (peek() == JsonToken.NULL) { nextNull(); Double.NaN } else nextDouble()

    fun load(ctx: Context): List<Platform> {
        cache?.let { return it }
        return readCompact(file(ctx)).also { cache = it }
    }

    fun readCompact(f: File): List<Platform> {
        val list = ArrayList<Platform>(20000)
        f.forEachLine { line ->
            val p = line.split('\t')
            if (p.size >= 4) {
                val lat = p[1].toDoubleOrNull()
                val lon = p[2].toDoubleOrNull()
                if (lat != null && lon != null) list += Platform(p[0], lat, lon, p[3].split(',').filter { it.isNotBlank() })
            }
        }
        return list
    }

    /** Nejbližší zastávky (skupiny nástupišť se stejným názvem) v daném okruhu. */
    fun nearest(ctx: Context, lat: Double, lon: Double, radius: Int, max: Int): List<NearbyStop> =
        nearestIn(load(ctx), lat, lon, radius, max)

    fun nearestIn(platforms: List<Platform>, lat: Double, lon: Double, radius: Int, max: Int): List<NearbyStop> {
        data class Acc(var dist: Double, val ids: MutableList<String>)
        val groups = HashMap<String, Acc>()
        for (p in platforms) {
            val d = distanceM(lat, lon, p.lat, p.lon)
            if (d > radius) continue
            val acc = groups.getOrPut(p.group) { Acc(d, mutableListOf()) }
            if (d < acc.dist) acc.dist = d
            acc.ids += p.ids
        }
        return groups.entries
            .sortedBy { it.value.dist }
            .take(max)
            .map { NearbyStop(it.key, it.value.dist.roundToInt(), it.value.ids.distinct()) }
    }

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
