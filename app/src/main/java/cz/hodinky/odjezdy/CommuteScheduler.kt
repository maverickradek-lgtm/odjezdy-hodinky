package cz.hodinky.odjezdy

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.ZonedDateTime

/**
 * Plánuje automatické spuštění hlídání vlaků (přesný budík v AlarmManageru).
 * Vždy je naplánovaný jen nejbližší start; po každém spuštění se naplánuje další.
 */
object CommuteScheduler {
    private const val TAG = "Odjezdy"
    const val EXTRA_WATCH = "watch"

    data class Next(val watch: CommuteWatch, val startAt: ZonedDateTime, val target: ZonedDateTime)

    /** Nejbližší budoucí začátek hlídání (nebo hlídání, které právě mělo začít). */
    fun next(prefs: Prefs, now: ZonedDateTime = ZonedDateTime.now(CommuteWatch.ZONE)): Next? = nextOf(prefs.watches(), now)

    fun nextOf(watches: List<CommuteWatch>, now: ZonedDateTime): Next? {
        val candidates = mutableListOf<Next>()
        for (w in watches.filter { it.enabled && it.stopIds.isNotEmpty() }) {
            for (dayOffset in 0..7) {
                val day = now.plusDays(dayOffset.toLong())
                if (!w.isActiveDay(day)) continue
                val target = w.targetOn(day)
                val start = target.minusMinutes(w.leadMin.toLong())
                if (start.isAfter(now)) {
                    candidates += Next(w, start, target)
                    break
                }
            }
        }
        return candidates.minByOrNull { it.startAt.toInstant() }
    }

    /** Hlídání, které by mělo běžet právě teď (např. po uložení nastavení uprostřed okna). */
    fun activeNow(prefs: Prefs, now: ZonedDateTime = ZonedDateTime.now(CommuteWatch.ZONE)): List<CommuteWatch> =
        activeOf(prefs.watches(), now)

    fun activeOf(watches: List<CommuteWatch>, now: ZonedDateTime): List<CommuteWatch> =
        watches.filter { w ->
            if (!w.enabled || w.stopIds.isEmpty() || !w.isActiveDay(now)) return@filter false
            val target = w.targetOn(now)
            val start = target.minusMinutes(w.leadMin.toLong())
            !now.isBefore(start) && now.isBefore(target.plusMinutes(w.toleranceMin.toLong()))
        }

    /** Proč se dnes nehlídá (když by se jinak hlídalo), nebo null. */
    fun todayOff(prefs: Prefs, now: ZonedDateTime = ZonedDateTime.now(CommuteWatch.ZONE)): String? =
        todayOffOf(prefs.watches(), now)

    fun todayOffOf(watches: List<CommuteWatch>, now: ZonedDateTime): String? {
        val today = watches.filter { it.enabled && it.stopIds.isNotEmpty() && now.dayOfWeek in it.days }
        if (today.isEmpty()) return null
        val reasons = today.map { it.offReason(now) }
        return if (reasons.all { it != null }) reasons.first() else null
    }

    /** Přeskočí dnešek: zastaví běžící hlídání a naplánuje další pracovní den. */
    fun skipToday(ctx: Context) {
        val prefs = Prefs(ctx)
        prefs.pause = prefs.pause.copy(skipDate = ZonedDateTime.now(CommuteWatch.ZONE).toLocalDate())
        CommuteService.stop(ctx)
        schedule(ctx)
    }

    private fun pendingIntent(ctx: Context, watchIndex: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 100,
            Intent(ctx, CommuteAlarmReceiver::class.java).putExtra(EXTRA_WATCH, watchIndex),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** Naplánuje nejbližší start. Vrací popis pro uživatele. */
    fun schedule(ctx: Context): String {
        val prefs = Prefs(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)!!
        val n = next(prefs)
        if (n == null) {
            am.cancel(pendingIntent(ctx, 0))
            return "Žádné sledování není zapnuté."
        }
        val pi = pendingIntent(ctx, n.watch.index)
        val at = n.startAt.toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        val desc = "Další hlídání: ${n.watch.label}, ${day(n.startAt)} od ${n.startAt.toLocalTime().format(CommuteWatch.HHMM)}" +
            (if (exact) "" else " (nepřesně – povol „Budíky a připomínky“)")
        Log.i(TAG, desc)
        return desc
    }

    private fun day(z: ZonedDateTime): String {
        val today = ZonedDateTime.now(CommuteWatch.ZONE).toLocalDate()
        return when (z.toLocalDate()) {
            today -> "dnes"
            today.plusDays(1) -> "zítra"
            else -> "${z.dayOfMonth}. ${z.monthValue}."
        }
    }
}

/** Spuštění budíkem: rozjede hlídání a naplánuje další start. */
class CommuteAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val idx = intent.getIntExtra(CommuteScheduler.EXTRA_WATCH, -1)
        if (idx >= 0) CommuteService.start(context, idx)
        CommuteScheduler.schedule(context)
    }
}

/** Akce „Přeskočit dnes“ z upozornění. */
class SkipTodayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CommuteScheduler.skipToday(context)
        context.getSystemService(android.app.NotificationManager::class.java)?.let { nm ->
            nm.notify(
                CommuteService.ID_SKIPPED,
                android.app.Notification.Builder(context, "running")
                    .setSmallIcon(R.drawable.ic_tram)
                    .setContentTitle("Dnes se nehlídá")
                    .setContentText(CommuteScheduler.schedule(context))
                    .setAutoCancel(true)
                    .build()
            )
        }
    }
}

/** Po restartu telefonu nebo aktualizaci aplikace znovu naplánuje budík. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CommuteScheduler.schedule(context)
        UpdateJobService.schedule(context)
        CommuteScheduler.activeNow(Prefs(context)).forEach { CommuteService.start(context, it.index) }
    }
}
