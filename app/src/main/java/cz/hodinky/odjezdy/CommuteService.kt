package cz.hodinky.odjezdy

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import java.time.ZonedDateTime

/**
 * Hlídání konkrétního vlaku: od [CommuteWatch.leadMin] minut před odjezdem každou minutu stáhne
 * tabuli odjezdů a aktualizuje notifikaci se skutečným časem odjezdu. Skončí, až vlak odjede.
 */
class CommuteService : Service() {

    companion object {
        private const val TAG = "Odjezdy"
        private const val ID_RUNNING = 10
        private const val ID_WATCH_BASE = 20
        private const val INTERVAL_MS = 60_000L
        const val ACTION_STOP = "cz.hodinky.odjezdy.COMMUTE_STOP"

        fun start(ctx: Context, watchIndex: Int) {
            ctx.startForegroundService(
                Intent(ctx, CommuteService::class.java).putExtra(CommuteScheduler.EXTRA_WATCH, watchIndex)
            )
        }
    }

    private class Job(val watch: CommuteWatch, val targetMs: Long, val endMs: Long) {
        var seen = false
        var lastKey: String? = null
    }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var prefs: Prefs
    private val jobs = HashMap<Int, Job>()

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            for ((idx, job) in jobs.toMap()) {
                val done = try { refresh(job, now) } catch (e: Exception) {
                    Log.w(TAG, "Hlídání selhalo", e)
                    post(job, "${job.watch.label}: chyba", e.message ?: e.javaClass.simpleName, alert = false)
                    false
                }
                if (done || now > job.endMs) jobs.remove(idx)
            }
            if (jobs.isEmpty()) stopSelf() else handler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        DepartureService.ensureChannels(this)
        thread = HandlerThread("hlidani").also { it.start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ID_RUNNING, runningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == ACTION_STOP) {
            jobs.clear()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val idx = intent?.getIntExtra(CommuteScheduler.EXTRA_WATCH, -1) ?: -1
        if (idx in 0 until CommuteWatch.COUNT) {
            val w = prefs.watch(idx)
            val now = ZonedDateTime.now(CommuteWatch.ZONE)
            var target = w.targetOn(now)
            // Ruční test večer po odjezdu: použij zítřejší vlak.
            if (now.isAfter(target.plusMinutes(w.toleranceMin.toLong()))) target = target.plusDays(1)
            val targetMs = target.toInstant().toEpochMilli()
            jobs[idx] = Job(w, targetMs, targetMs + 90 * 60_000L)
        }
        if (jobs.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    /** Vrací true, když je hlídání hotové. */
    private fun refresh(job: Job, now: Long): Boolean {
        val minutesAfter = (((job.targetMs - now) / 60_000).toInt() + job.watch.toleranceMin + 5).coerceIn(20, 600)
        val board = GolemioClient.board(
            prefs.apiKey, job.watch.stopIds,
            minutesAfter = minutesAfter, limit = 60, minutesBefore = 30, includeCanceled = true,
        )
        // Mimořádnosti PID pro sledované linky (např. S9) – přidáme k textům z tabule odjezdů.
        val lines = job.watch.lines.ifEmpty {
            board.departures.filter { job.watch.matches(it) }.map { it.line }.distinct()
        }
        val alerts = PidAlerts.forLines(lines, now)
        val withAlerts = board.copy(infotexts = (alerts + board.infotexts).distinct())
        val r = CommuteFormatter.format(job.watch, now, job.targetMs, withAlerts, job.seen)
        val picked = CommuteFormatter.pick(job.watch, job.targetMs, board.departures)
        if (picked != null) job.seen = true
        // Aktualizuj i widget na ploše.
        WidgetCache.save(
            this,
            CommuteStatus(
                job.watch, job.targetMs, picked,
                board.departures.filter { job.watch.matches(it) && it !== picked && it.timeMs >= now }.sortedBy { it.scheduledMs }.take(3),
                withAlerts.infotexts, now,
            ),
        )
        // Zavibrovat jen při první zprávě nebo když se změní zpoždění / kolej / zrušení.
        val alert = job.lastKey == null || job.lastKey != r.key
        job.lastKey = r.key
        post(job, r.title, r.body, alert)
        prefs.lastText = "${r.title}\n${r.body}"
        return r.finished
    }

    private fun post(job: Job, title: String, body: String, alert: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)!!
        val id = ID_WATCH_BASE + job.watch.index
        val n = Notification.Builder(this, "watch")
            .setSmallIcon(R.drawable.ic_tram)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull() ?: "")
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .setCategory(Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(!alert)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .build()
        // Nová notifikace (zrušit + poslat) Mi Fitness spolehlivě přepošle na hodinky.
        if (alert) nm.cancel(id)
        nm.notify(id, n)
    }

    private fun runningNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 2, Intent(this, CommuteService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, "running")
            .setSmallIcon(R.drawable.ic_tram)
            .setContentTitle("Hlídám vlak")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Zastavit", stopPi).build())
            .build()
    }
}
