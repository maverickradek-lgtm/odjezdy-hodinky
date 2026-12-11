package cz.hodinky.odjezdy

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.OffsetDateTime

/** Volání Golemio PID Departure Boards API (GET /v2/pid/departureboards). */
object GolemioClient {
    private const val BASE = "https://api.golemio.cz/v2/pid/departureboards"

    data class Departure(
        val line: String,
        val routeType: Int,
        val headsign: String,
        val stopId: String,
        val platform: String?,
        val timeMs: Long,
        val delayMin: Int?,
        /** Plánovaný odjezd podle jízdního řádu. */
        val scheduledMs: Long = timeMs,
        /** Např. "Os 2510". */
        val tripName: String? = null,
        /** true = Golemio zná aktuální zpoždění (vlak jede a je sledovaný). */
        val delayKnown: Boolean = delayMin != null,
        val canceled: Boolean = false,
        /** GTFS id spoje (shodné s jízdním řádem PID). */
        val tripId: String? = null,
        /** Odhad zpoždění podle přijíždějící soupravy (vlak sám ještě nejede). */
        val estimateNote: String? = null,
    )

    data class Board(val departures: List<Departure>, val infotexts: List<String>)

    class ApiException(message: String) : Exception(message)

    /** [ids] = GTFS id nástupišť (např. U400Z101P), API jich přijme nejvýš 100. Volat mimo hlavní vlákno. */
    fun departures(apiKey: String, ids: List<String>, minutesAfter: Int = 60, limit: Int = 80): List<Departure> =
        board(apiKey, ids, minutesAfter, limit).departures

    fun board(
        apiKey: String,
        ids: List<String>,
        minutesAfter: Int = 60,
        limit: Int = 80,
        minutesBefore: Int = 0,
        includeCanceled: Boolean = false,
        /** Začátek okna místo „teď“ (např. kolem plánovaného odjezdu sledovaného vlaku). */
        timeFromMs: Long? = null,
    ): Board {
        if (apiKey.isBlank()) throw ApiException("Chybí API klíč Golemio (zadej ho v aplikaci)")
        val query = buildString {
            ids.take(100).forEach { append("ids%5B%5D=").append(URLEncoder.encode(it, "UTF-8")).append('&') }
            append("minutesBefore=$minutesBefore&minutesAfter=$minutesAfter&limit=$limit&mode=departures&order=real")
            if (!includeCanceled) append("&skip=canceled")
            timeFromMs?.let {
                val t = java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.of("Europe/Prague")).toLocalDateTime()
                val txt = t.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))
                append("&timeFrom=").append(URLEncoder.encode(txt, "UTF-8"))
            }
        }
        val conn = URL("$BASE?$query").openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("X-Access-Token", apiKey)
        conn.setRequestProperty("Accept", "application/json")
        try {
            when (val code = conn.responseCode) {
                200 -> {}
                401, 403 -> throw ApiException("Golemio odmítlo API klíč (HTTP $code)")
                404 -> return Board(emptyList(), emptyList())
                429 -> throw ApiException("Příliš mnoho dotazů na Golemio, zkus delší interval")
                else -> throw ApiException("Golemio vrátilo chybu HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseBoard(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseTime(s: String): Long? =
        try { OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (e: Exception) { null }

    private fun JSONObject.str(name: String): String? =
        if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    fun parse(body: String): List<Departure> = parseBoard(body).departures

    fun parseBoard(body: String): Board {
        val root = JSONObject(body)
        val infos = ArrayList<String>()
        root.optJSONArray("infotexts")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.str("text")?.let { infos += it.trim() }
        }
        return Board(parseDepartures(root), infos.distinct())
    }

    private fun parseDepartures(root: JSONObject): List<Departure> {
        val arr = root.optJSONArray("departures") ?: return emptyList()
        val out = ArrayList<Departure>(arr.length())
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val route = d.optJSONObject("route") ?: JSONObject()
            val trip = d.optJSONObject("trip") ?: JSONObject()
            val stop = d.optJSONObject("stop") ?: JSONObject()
            val ts = d.optJSONObject("departure_timestamp") ?: continue
            val canceled = trip.optBoolean("is_canceled", false)
            val timeStr = ts.str("predicted") ?: ts.str("scheduled") ?: continue
            val timeMs = parseTime(timeStr) ?: continue
            val schedMs = ts.str("scheduled")?.let { parseTime(it) } ?: timeMs
            val delay = d.optJSONObject("delay")
            val delayMin = if (delay != null && delay.optBoolean("is_available", false) && !delay.isNull("minutes"))
                delay.optInt("minutes") else null
            out += Departure(
                line = route.str("short_name") ?: "?",
                routeType = if (route.isNull("type")) -1 else route.optInt("type", -1),
                headsign = trip.str("headsign") ?: "",
                stopId = stop.str("id") ?: "",
                platform = stop.str("platform_code"),
                timeMs = timeMs,
                delayMin = delayMin,
                scheduledMs = schedMs,
                tripName = trip.str("short_name"),
                delayKnown = delayMin != null,
                canceled = canceled,
                tripId = trip.str("id"),
            )
        }
        return out
    }
}
