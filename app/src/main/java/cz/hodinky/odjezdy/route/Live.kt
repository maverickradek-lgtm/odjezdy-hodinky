package cz.hodinky.odjezdy.route

import cz.hodinky.odjezdy.GolemioClient
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.OffsetDateTime

/** Živá data o spojích z Golemia: poloha, zpoždění, nástupiště. */
object Live {

    data class RideLive(val delayMin: Int?, val platform: String?, val canceled: Boolean)

    data class TripLive(
        val tracking: Boolean,
        val canceled: Boolean,
        val delaySec: Int?,
        /** Poslední a další zastávka podle pořadí ve spoji (0 = první). */
        val lastPos: Int?,
        val nextPos: Int?,
        val lastStopId: String?,
        val lat: Double?,
        val lon: Double?,
        val updatedMs: Long?,
        val speedKmh: Int?,
        val vehicle: String?,
        val operator: String?,
        val vehicleType: String?,
        val airConditioned: Boolean?,
        val wheelchair: Boolean?,
    )

    private fun get(apiKey: String, url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("X-Access-Token", apiKey)
        conn.setRequestProperty("Accept", "application/json")
        try {
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                404 -> null
                401, 403 -> throw GolemioClient.ApiException("Golemio odmítlo API klíč (HTTP $code)")
                else -> throw GolemioClient.ApiException("Golemio vrátilo chybu HTTP $code")
            }
        } finally { conn.disconnect() }
    }

    private fun JSONObject.strOrNull(n: String): String? = if (!has(n) || isNull(n)) null else optString(n).takeIf { it.isNotBlank() }
    private fun JSONObject.intOrNull(n: String): Int? = if (!has(n) || isNull(n)) null else optInt(n)
    private fun JSONObject.boolOrNull(n: String): Boolean? = if (!has(n) || isNull(n)) null else optBoolean(n)

    /** Poloha a zpoždění spoje (null = spoj zatím nejede nebo o něm Golemio neví). Volat mimo hlavní vlákno. */
    fun trip(apiKey: String, tripId: String): TripLive? {
        val body = get(apiKey, "https://api.golemio.cz/v2/vehiclepositions/" + URLEncoder.encode(tripId, "UTF-8") +
            "?includeNotTracking=true&preferredTimezone=Europe%2FPrague") ?: return null
        val root = JSONObject(body)
        val props = root.optJSONObject("properties") ?: return null
        val lp = props.optJSONObject("last_position") ?: return null
        val trip = props.optJSONObject("trip") ?: JSONObject()
        val coords = root.optJSONObject("geometry")?.optJSONArray("coordinates")
        val delay = lp.optJSONObject("delay")
        val last = lp.optJSONObject("last_stop")
        val next = lp.optJSONObject("next_stop")
        val ts = lp.strOrNull("origin_timestamp")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        val agency = trip.optJSONObject("agency_name")
        val vtype = trip.optJSONObject("vehicle_type")
        return TripLive(
            tracking = lp.optBoolean("tracking", false),
            canceled = lp.optBoolean("is_canceled", false),
            delaySec = delay?.intOrNull("actual"),
            lastPos = last?.intOrNull("sequence")?.minus(1),
            nextPos = next?.intOrNull("sequence")?.minus(1),
            lastStopId = last?.strOrNull("id"),
            lat = coords?.optDouble(1)?.takeIf { !it.isNaN() },
            lon = coords?.optDouble(0)?.takeIf { !it.isNaN() },
            updatedMs = ts,
            speedKmh = lp.intOrNull("speed"),
            vehicle = trip.strOrNull("vehicle_registration_number"),
            operator = agency?.strOrNull("real") ?: agency?.strOrNull("scheduled"),
            vehicleType = vtype?.strOrNull("description_cs"),
            airConditioned = trip.boolOrNull("air_conditioned"),
            wheelchair = trip.boolOrNull("wheelchair_accessible"),
        )
    }

    /**
     * Zpoždění a nástupiště pro jízdy ve vyhledaných spojeních (jen ty, které odjíždějí do 2 hodin).
     * Klíč výsledku = tripId.
     */
    fun rides(apiKey: String, tt: Timetable, journeys: List<Journey>, nowMs: Long): Map<String, RideLive> {
        data class Want(val stop: Int, val tripId: String, val depMs: Long)
        val wants = ArrayList<Want>()
        for (j in journeys) {
            val midnight = j.date.atStartOfDay(cz.hodinky.odjezdy.CommuteWatch.ZONE).toInstant().toEpochMilli()
            for (r in j.rides) {
                val depMs = midnight + r.dep * 60_000L
                if (depMs < nowMs - 30 * 60_000L || depMs > nowMs + 120 * 60_000L) continue
                wants += Want(tt.patStops[r.pattern][r.fromPos], tt.tripId[r.trip], depMs)
            }
        }
        val out = HashMap<String, RideLive>()
        for ((stop, list) in wants.groupBy { it.stop }) {
            if (list.all { out.containsKey(it.tripId) }) continue
            val minAfter = (((list.maxOf { it.depMs } - nowMs) / 60_000).toInt() + 15).coerceIn(5, 300)
            val board = runCatching {
                GolemioClient.board(apiKey, listOf(tt.stopId[stop]), minutesAfter = minAfter, limit = 300, minutesBefore = 30, includeCanceled = true)
            }.getOrNull() ?: continue
            val ids = list.map { it.tripId }.toSet()
            for (d in board.departures) {
                val id = d.tripId ?: continue
                if (id in ids) out[id] = RideLive(if (d.delayKnown) d.delayMin else null, d.platform, d.canceled)
            }
        }
        return out
    }
}
