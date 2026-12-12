package cz.hodinky.odjezdy

import java.time.Instant
import kotlin.math.abs

/** Vybere sledovaný vlak z tabule odjezdů a vytvoří krátký text pro hodinky. */
object CommuteFormatter {

    data class Result(
        val title: String,
        val body: String,
        /** Shrnutí podstatného stavu; když se změní, hodinky mají znovu zavibrovat. */
        val key: String,
        /** Vlak už odjel (nebo zmizel z tabule po plánovaném čase) – hlídání lze ukončit. */
        val finished: Boolean,
    )

    private fun hm(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(CommuteWatch.ZONE).toLocalTime().format(CommuteWatch.HHMM)

    fun pick(watch: CommuteWatch, targetMs: Long, deps: List<GolemioClient.Departure>): GolemioClient.Departure? =
        deps.filter { watch.matches(it) }
            .filter { abs(it.scheduledMs - targetMs) <= watch.toleranceMin * 60_000L }
            .minByOrNull { abs(it.scheduledMs - targetMs) }

    fun format(
        watch: CommuteWatch,
        nowMs: Long,
        targetMs: Long,
        board: GolemioClient.Board,
        seenBefore: Boolean,
    ): Result {
        val train = pick(watch, targetMs, board.departures)
        val others = board.departures
            .filter { watch.matches(it) && !it.canceled && it !== train && it.timeMs >= nowMs - 30_000 }
            .sortedBy { it.timeMs }
        val sb = StringBuilder()

        if (train == null) {
            // Vlak na tabuli není: buď už odjel, nebo v tomto čase nejede.
            val finished = seenBefore || nowMs > targetMs + 2 * 60_000
            val title = if (seenBefore) "${watch.label}: vlak odjel" else "Vlak ${watch.time.format(CommuteWatch.HHMM)} nenalezen"
            others.take(2).forEach { sb.append(alt(it)).append('\n') }
            if (others.isEmpty()) sb.append("Žádný další vlak v příští hodině\n")
            appendInfo(sb, board.infotexts)
            return Result(title, sb.toString().trim(), "none:$seenBefore", finished)
        }

        val sched = hm(train.scheduledMs)
        val real = hm(train.timeMs)
        val delay = train.delayMin ?: ((train.timeMs - train.scheduledMs) / 60_000).toInt()
        val minsLeft = ((train.timeMs - nowMs) / 60_000).toInt()

        val plat = train.platform?.takeIf { it.isNotBlank() }?.let { " · kol. $it" } ?: ""
        val title = when {
            train.canceled -> "${train.line} $sched ZRUŠEN" + (others.firstOrNull()?.let { " → jeď ${hm(it.timeMs)}" } ?: "")
            !train.delayKnown && train.estimateNote != null && delay >= 1 -> "${train.line} ~$real (odhad +$delay) místo $sched$plat"
            !train.delayKnown && train.estimateNote != null -> "${train.line} $sched asi včas$plat"
            !train.delayKnown -> "${train.line} $sched (zatím bez polohy)$plat"
            delay >= 1 -> "${train.line} $real (+$delay) místo $sched$plat"
            else -> "${train.line} $sched včas$plat"
        }
        sb.append(train.tripName ?: train.line).append(" → ").append(train.headsign).append('\n')
        if (!train.canceled) {
            sb.append(if (minsLeft <= 0) "Odjíždí teď" else "Odjezd za $minsLeft min")
            if (!train.platform.isNullOrBlank()) sb.append(", kolej ").append(train.platform)
            sb.append('\n')
            leaveText(watch, train, nowMs, others)?.let { sb.append(it).append('\n') }
        }
        train.estimateNote?.let { sb.append(it).append('\n') }
        if (train.canceled) {
            val alt = others.firstOrNull()
            if (alt != null) sb.append("Místo něj: ").append(alt(alt))
                .append(alt.platform?.takeIf { it.isNotBlank() }?.let { ", kolej $it" } ?: "").append('\n')
            else sb.append("Další spoj v příští hodině není – hledej v záložce Spojení\n")
        } else {
            others.firstOrNull()?.let { sb.append("Další: ").append(alt(it)).append('\n') }
        }
        appendInfo(sb, board.infotexts)

        val key = listOf(train.canceled, train.delayKnown, delay, train.platform ?: "", train.estimateNote != null).joinToString("|")
        // Hotovo, až vlak odjede (2 min po skutečném odjezdu).
        val finished = !train.canceled && nowMs > train.timeMs + 2 * 60_000
        return Result(title, sb.toString().trim(), key, finished)
    }

    /** „Vyraz v 6:12 (za 7 min)“ podle času chůze na zastávku; null, když chůze není nastavená. */
    fun leaveText(watch: CommuteWatch, train: GolemioClient.Departure, nowMs: Long, others: List<GolemioClient.Departure> = emptyList()): String? {
        if (watch.walkMin <= 0) return null
        val leaveMs = train.timeMs - watch.walkMin * 60_000L
        val m = Math.floorDiv(leaveMs - nowMs, 60_000L).toInt()
        return when {
            m >= 1 -> "Vyraz v ${hm(leaveMs)} (za $m min)"
            m == 0 -> "Vyraz teď"
            else -> "Pěšky (${watch.walkMin} min) už to nestihneš" +
                (others.firstOrNull { it.timeMs - watch.walkMin * 60_000L >= nowMs }?.let { " – další ${alt(it)}" } ?: "")
        }
    }

    private fun alt(d: GolemioClient.Departure): String {
        val delay = d.delayMin ?: 0
        val s = StringBuilder("${d.line} ${hm(d.scheduledMs)}")
        if (d.canceled) s.append(" zrušen") else if (delay >= 1) s.append(" (+").append(delay).append(')')
        return s.toString()
    }

    /** Mimořádnosti PID na lince / zastávce – nejbližší dostupná náhrada „důvodu zpoždění“. */
    private fun appendInfo(sb: StringBuilder, infos: List<String>) {
        infos.take(2).forEach {
            val short = if (it.length > 100) it.take(97) + "…" else it
            sb.append(short).append('\n')
        }
    }
}
