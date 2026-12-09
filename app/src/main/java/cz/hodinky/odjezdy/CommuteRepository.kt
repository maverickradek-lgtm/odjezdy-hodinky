package cz.hodinky.odjezdy

import android.content.Context
import java.time.ZonedDateTime

/** Stav sledovaného vlaku pro domovskou obrazovku, widget i notifikace. */
data class CommuteStatus(
    val watch: CommuteWatch,
    val targetMs: Long,
    /** Sledovaný vlak (null = na tabuli zatím/už není). */
    val train: GolemioClient.Departure?,
    /** Další vlaky stejným směrem. */
    val next: List<GolemioClient.Departure>,
    /** Mimořádnosti na lince a u zastávky. */
    val alerts: List<String>,
    val updatedMs: Long,
    val error: String? = null,
) {
    val delayMin: Int
        get() = train?.let { it.delayMin ?: ((it.timeMs - it.scheduledMs) / 60_000).toInt() } ?: 0
}

object CommuteRepository {

    /** Který sledovaný vlak je teď „nejbližší“ (ráno do práce, odpoledne domů). */
    fun currentWatch(prefs: Prefs, now: ZonedDateTime = ZonedDateTime.now(CommuteWatch.ZONE)): Pair<CommuteWatch, ZonedDateTime>? {
        val options = mutableListOf<Pair<CommuteWatch, ZonedDateTime>>()
        for (w in prefs.watches().filter { it.enabled && it.stopIds.isNotEmpty() }) {
            for (d in 0..7) {
                val day = now.plusDays(d.toLong())
                if (!w.isActiveDay(day)) continue
                val target = w.targetOn(day)
                // Vlak je „aktuální“ ještě chvíli po plánovaném odjezdu (může mít zpoždění).
                if (target.plusMinutes(w.toleranceMin.toLong()).isAfter(now)) {
                    options += w to target
                    break
                }
            }
        }
        return options.minByOrNull { it.second.toInstant() }
    }

    /** Stáhne aktuální stav (volat mimo hlavní vlákno). */
    fun load(ctx: Context, watch: CommuteWatch, targetMs: Long, nowMs: Long = System.currentTimeMillis()): CommuteStatus {
        val prefs = Prefs(ctx)
        return try {
            val minutesAfter = (((targetMs - nowMs) / 60_000).toInt() + watch.toleranceMin + 60).coerceIn(30, 4000)
            val board = GolemioClient.board(
                prefs.apiKey, watch.stopIds,
                minutesAfter = minutesAfter, limit = 80, minutesBefore = 30, includeCanceled = true,
            )
            val lines = watch.lines.ifEmpty { board.departures.filter { watch.matches(it) }.map { it.line }.distinct() }
            val alerts = (PidAlerts.forLines(lines, nowMs) + board.infotexts).distinct()
            val train = CommuteFormatter.pick(watch, targetMs, board.departures)
            val next = board.departures
                .filter { watch.matches(it) && it !== train && it.timeMs >= nowMs - 30_000 && it.scheduledMs > (train?.scheduledMs ?: 0) }
                .sortedBy { it.scheduledMs }
                .take(3)
            CommuteStatus(watch, targetMs, train, next, alerts, nowMs).also { WidgetCache.save(ctx, it) }
        } catch (e: Exception) {
            CommuteStatus(watch, targetMs, null, emptyList(), emptyList(), nowMs, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Nejbližší sledovaný vlak, nebo null když není nic nastaveno. */
    fun loadCurrent(ctx: Context): CommuteStatus? {
        val (w, target) = currentWatch(Prefs(ctx)) ?: return null
        return load(ctx, w, target.toInstant().toEpochMilli())
    }
}
