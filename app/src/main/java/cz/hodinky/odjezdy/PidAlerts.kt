package cz.hodinky.odjezdy

import org.xmlpull.v1.XmlPullParserFactory
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Aktuální mimořádnosti PID z veřejného RSS (https://pid.cz/feed/rss-mimoradnosti/).
 * PID neuvádí důvod zpoždění konkrétního vlaku, ale mimořádnost na lince (porucha, výluka,
 * snížená kapacita…) je obvykle právě to vysvětlení.
 */
object PidAlerts {
    private const val URL_ALERTS = "https://pid.cz/feed/rss-mimoradnosti/"
    private const val CACHE_MS = 5 * 60_000L

    data class Alert(val title: String, val lines: List<String>, val fromMs: Long?, val toMs: Long?)

    @Volatile private var cached: List<Alert> = emptyList()
    @Volatile private var cachedAt = 0L

    /** Mimořádnosti platné teď pro některou z [lines]. Chyby sítě ignoruje (vrací prázdný seznam). */
    fun forLines(lines: Collection<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (lines.isEmpty()) return emptyList()
        val all = try { fetch(nowMs) } catch (e: Exception) { return emptyList() }
        return filterFor(all, lines, nowMs)
    }

    /** Texty mimořádností platných v [nowMs] pro některou z [lines]. */
    fun filterFor(all: List<Alert>, lines: Collection<String>, nowMs: Long): List<String> {
        return all.filter { a ->
            a.lines.any { l -> lines.any { it.equals(l, ignoreCase = true) } } &&
                (a.fromMs == null || a.fromMs <= nowMs) && (a.toMs == null || nowMs <= a.toMs)
        }.map { a ->
            val ls = a.lines.filter { l -> lines.any { it.equals(l, ignoreCase = true) } }.distinct()
            "Na ${ls.joinToString(", ")}: ${a.title}"
        }.distinct()
    }

    @Synchronized
    private fun fetch(nowMs: Long): List<Alert> {
        if (nowMs - cachedAt < CACHE_MS) return cached
        val conn = URL(URL_ALERTS).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        try {
            if (conn.responseCode != 200) throw RuntimeException("PID RSS HTTP ${conn.responseCode}")
            val list = conn.inputStream.use { parse(it) }
            cached = list
            cachedAt = nowMs
            return list
        } finally {
            conn.disconnect()
        }
    }

    fun parse(input: InputStream): List<Alert> {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        val out = ArrayList<Alert>()
        var inItem = false
        var title = ""
        var lines = ArrayList<String>()
        var from: Long? = null
        var to: Long? = null
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "item" -> { inItem = true; title = ""; lines = ArrayList(); from = null; to = null }
                    "title" -> if (inItem) title = p.nextText().trim()
                    "line" -> if (inItem) p.nextText().trim().takeIf { it.isNotEmpty() }?.let { lines += it }
                    "dateFrom" -> if (inItem) from = p.nextText().trim().toLongOrNull()?.times(1000)
                    "dateTo" -> if (inItem) to = p.nextText().trim().toLongOrNull()?.times(1000)
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "item") {
                inItem = false
                if (title.isNotEmpty()) out += Alert(title, lines, from, to)
            }
            ev = p.next()
        }
        return out
    }
}
