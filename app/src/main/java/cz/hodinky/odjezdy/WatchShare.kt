package cz.hodinky.odjezdy

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.util.Base64

/**
 * Sdílení jednoho hlídaného spoje odkazem nebo QR kódem: odjezdy://watch?d=<data>.
 * Data jsou jen nastavení spoje (žádný API klíč ani nic osobního).
 */
object WatchShare {
    private const val PREFIX = "odjezdy://watch?d="
    private val CODE = Regex("odjezdy://watch\\?d=([A-Za-z0-9_-]+)")

    fun link(w: CommuteWatch): String {
        val o = JSONObject()
            .put("v", 1)
            .put("label", w.label)
            .put("stops", JSONArray(w.stopIds))
            .put("stopName", w.stopName)
            .put("time", w.time.format(CommuteWatch.HHMM))
            .put("lines", JSONArray(w.lines))
            .put("incl", w.headsignInclude)
            .put("excl", w.headsignExclude)
            .put("lead", w.leadMin)
            .put("days", w.days.map { it.value }.sorted().joinToString(""))
            .put("holidays", w.skipHolidays)
            .put("walk", w.walkMin)
        val data = Base64.getUrlEncoder().withoutPadding().encodeToString(o.toString().toByteArray(Charsets.UTF_8))
        return PREFIX + data
    }

    /** Najde sdílený spoj v textu (odkaz, celá zpráva z chatu…). Vrací spoj s index = 0, nebo null. */
    fun parse(text: String?): CommuteWatch? {
        val m = CODE.find(text ?: return null) ?: return null
        return runCatching {
            val o = JSONObject(String(Base64.getUrlDecoder().decode(m.groupValues[1]), Charsets.UTF_8))
            fun list(name: String) = o.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            val stops = list("stops")
            val time = CommuteWatch.parseTime(o.getString("time")) ?: return null
            if (stops.isEmpty()) return null
            CommuteWatch(
                index = 0, enabled = true,
                label = o.optString("label").ifBlank { "Sdílený spoj" }.take(60),
                stopIds = stops.take(100),
                time = time,
                lines = list("lines"),
                headsignInclude = o.optString("incl"),
                headsignExclude = o.optString("excl"),
                leadMin = o.optInt("lead", 30).coerceIn(5, 120),
                days = o.optString("days").mapNotNull { c -> c.digitToIntOrNull()?.takeIf { it in 1..7 }?.let { DayOfWeek.of(it) } }.toSet()
                    .ifEmpty { CommuteWatch.WORKDAYS },
                stopName = o.optString("stopName"),
                skipHolidays = o.optBoolean("holidays", true),
                walkMin = o.optInt("walk", 0).coerceIn(0, 120),
            )
        }.getOrNull()
    }
}
