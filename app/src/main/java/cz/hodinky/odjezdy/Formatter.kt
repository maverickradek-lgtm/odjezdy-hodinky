package cz.hodinky.odjezdy

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Převede odjezdy na krátký text vhodný pro malý displej hodinek. */
object Formatter {
    data class Text(val title: String, val body: String)

    private const val HEADSIGN_MAX = 15

    fun format(
        nowMs: Long,
        stops: List<StopsRepository.NearbyStop>,
        departures: List<GolemioClient.Departure>,
        prefs: Prefs,
    ): Text {
        val clock = SimpleDateFormat("HH:mm", Locale.forLanguageTag("cs-CZ")).format(Date(nowMs))
        if (stops.isEmpty()) return Text("Odjezdy $clock", "Žádná zastávka do ${prefs.radius} m")

        val stopIndex = HashMap<String, Int>()
        stops.forEachIndexed { i, s -> s.ids.forEach { stopIndex.putIfAbsent(it, i) } }

        val byStop = departures
            .filter { !it.canceled && it.timeMs >= nowMs - 30_000 && prefs.allowsRouteType(it.routeType) }
            .groupBy { stopIndex[it.stopId] ?: -1 }

        val sb = StringBuilder()
        stops.forEachIndexed { i, stop ->
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(stop.name).append(" · ").append(stop.distance).append(" m")
            val list = byStop[i].orEmpty().sortedBy { it.timeMs }.take(prefs.perStop)
            if (list.isEmpty()) sb.append("\n  nic v příští hodině")
            for (d in list) sb.append('\n').append(line(nowMs, d))
        }
        return Text("${stops.first().name} $clock", sb.toString())
    }

    private fun line(nowMs: Long, d: GolemioClient.Departure): String {
        val mins = ((d.timeMs - nowMs) / 60_000).toInt()
        val whenText = if (mins <= 0) "teď" else "$mins min"
        val head = if (d.headsign.length > HEADSIGN_MAX) d.headsign.take(HEADSIGN_MAX - 1) + "." else d.headsign
        val sb = StringBuilder("${d.line} $head $whenText")
        if (d.delayMin != null && d.delayMin >= 1) sb.append(" +").append(d.delayMin)
        // U vlaků je užitečná kolej / nástupiště.
        if (d.routeType == 2 && !d.platform.isNullOrBlank()) sb.append(" k.").append(d.platform)
        return sb.toString()
    }
}
