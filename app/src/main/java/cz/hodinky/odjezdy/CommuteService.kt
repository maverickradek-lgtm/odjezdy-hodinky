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
 * tabuli odjezdů a obnoví widget. Na hodinky (notifikací) posílá jen málokdy:
 *  - jednou na začátku hlídání,
 *  - jednou ~[REMINDER_MIN] minut před skutečným odjezdem,
 *  - při zrušení, změně koleje nebo změně zpoždění o [DELAY_STEP_MIN]+ minuty (lze vypnout),
 *  - na požádání tlačítkem v aplikaci ([sendOnce]).
 * Mezi tím notifikaci vůbec nepřepisuje, aby ji Mi Fitness znovu nepřeposílal.
 */
class CommuteService : Service() {

    companion object {
        private const val TAG = "Odjezdy"
        private const val ID_RUNNING = 10
        private const val ID_WATCH_BASE = 20
        private const val INTERVAL_MS = 60_000L
        private const val REMINDER_MIN = 10
        private const val DELAY_STEP_MIN = 3
        const val ACTION_STOP = "cz.hodinky.odjezdy.COMMUTE_STOP"
        const val ACTION_SEND_ONCE = "cz.hodinky.odjezdy.COMMUTE_SEND_ONCE"

        fun start(ctx: Context, watchIndex: Int) {
            ctx.startForegroundService(
                Intent(ctx, CommuteService::class.java).putExtra(CommuteScheduler.EXTRA_WATCH, watchIndex)
            )
        }

        /** Jednorázově pošle aktuální stav vlaku na hodinky (bez dalšího hlídání). */
        fun sendOnce(ctx: Context, watchIndex: Int) {
            ctx.startForegroundService(
                Intent(ctx, CommuteService::class.java).setAction(ACTION_SEND_ONCE)
                    .putExtra(CommuteScheduler.EXTRA_WATCH, watchIndex)
            )
        }
    }

    private class Job(val watch: CommuteWatch, val targetMs: Long, val endMs: Long) {
        var seen = false
        var posted = false
        var reminded = false
        var lastDelay: Int? = null
        var lastPlatform: String? = null
        var lastCanceled = false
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
                    // Chybu (např. výpadek sítě) na hodinky neposíláme, příště to zkusíme znovu.
                    Log.w(TAG, "Hlídání selhalo", e)
                    false
                }
                if (done || now > job.endMs) {
                    jobs.remove(idx)
                    // Vlak odjel: notifikaci potichu uklidíme.
                    getSystemService(NotificationManager::class.java)!!.cancel(ID_WATCH_BASE + idx)
                }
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
        if (intent?.action == ACTION_SEND_ONCE && idx in 0 until CommuteWatch.COUNT) {
            handler.post {
                try {
                    sendCurrent(idx)
                } catch (e: Exception) {
                    Log.w(TAG, "Odeslání selhalo", e)
                    post(idx, "Odjezdy: chyba", e.message ?: e.javaClass.simpleName)
                }
                if (jobs.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            return START_NOT_STICKY
        }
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
        prefs.lastText = "${r.title}\n${r.body}"
        if (r.finished) return true
        if (shouldNotify(job, picked, now)) post(job.watch.index, r.title, r.body)
        return false
    }

    /** Rozhodne, jestli teď poslat zprávu na hodinky. Většinou ne. */
    private fun shouldNotify(job: Job, train: GolemioClient.Departure?, now: Long): Boolean {
        if (!job.posted) {
            job.posted = true
            remember(job, train)
            return true
        }
        if (train == null) return false
        val delay = train.delayMin ?: ((train.timeMs - train.scheduledMs) / 60_000).toInt()
        val minsLeft = (train.timeMs - now) / 60_000
        var notify = false
        if (prefs.repostEachTime) {
            val prevDelay = job.lastDelay
            if (train.canceled != job.lastCanceled) notify = true
            if (!train.platform.isNullOrBlank() && job.lastPlatform != null && train.platform != job.lastPlatform) notify = true
            if (!train.platform.isNullOrBlank() && job.lastPlatform == null && minsLeft <= REMINDER_MIN) notify = true
            if (train.delayKnown && (prevDelay == null || kotlin.math.abs(delay - prevDelay) >= DELAY_STEP_MIN)) {
                // Poprvé známé zpoždění hlásíme jen, když je opravdu nějaké.
                if (prevDelay != null || delay >= DELAY_STEP_MIN) notify = true
            }
        }
        if (!job.reminded && !train.canceled && minsLeft in 0..REMINDER_MIN.toLong()) {
            job.reminded = true
            notify = true
        }
        if (notify) {
            if (minsLeft <= REMINDER_MIN) job.reminded = true
            remember(job, train)
        }
        return notify
    }

    private fun remember(job: Job, train: GolemioClient.Departure?) {
        if (train == null) return
        job.lastCanceled = train.canceled
        if (!train.platform.isNullOrBlank()) job.lastPlatform = train.platform
        if (train.delayKnown) job.lastDelay = train.delayMin ?: ((train.timeMs - train.scheduledMs) / 60_000).toInt()
    }

    /** Jednorázové odeslání aktuálního stavu (tlačítko v aplikaci). */
    private fun sendCurrent(idx: Int) {
        val w = prefs.watch(idx)
        val now = System.currentTimeMillis()
        val zNow = ZonedDateTime.now(CommuteWatch.ZONE)
        var target = w.targetOn(zNow)
        if (zNow.isAfter(target.plusMinutes(w.toleranceMin.toLong()))) target = target.plusDays(1)
        val targetMs = target.toInstant().toEpochMilli()
        val minutesAfter = (((targetMs - now) / 60_000).toInt() + w.toleranceMin + 5).coerceIn(20, 600)
        val board = GolemioClient.board(prefs.apiKey, w.stopIds, minutesAfter = minutesAfter, limit = 60, minutesBefore = 30, includeCanceled = true)
        val lines = w.lines.ifEmpty { board.departures.filter { w.matches(it) }.map { it.line }.distinct() }
        val withAlerts = board.copy(infotexts = (PidAlerts.forLines(lines, now) + board.infotexts).distinct())
        val r = CommuteFormatter.format(w, now, targetMs, withAlerts, false)
        post(idx, r.title, r.body)
    }

    /** Pošle novou notifikaci (Mi Fitness ji přepošle na hodinky a ty zavibrují). */
    private fun post(watchIndex: Int, title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java)!!
        val id = ID_WATCH_BASE + watchIndex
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
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .build()
        // Nová notifikace (zrušit + poslat) Mi Fitness spolehlivě přepošle na hodinky.
        nm.cancel(id)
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
