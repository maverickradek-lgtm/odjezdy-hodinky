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
 *  - jednou ~10 minut (nastavitelné) před skutečným odjezdem,
 *  - při zrušení, změně koleje nebo změně zpoždění o 3+ minuty (nastavitelné) (lze vypnout),
 *  - na požádání tlačítkem v aplikaci ([sendOnce]).
 * Mezi tím notifikaci vůbec nepřepisuje, aby ji Mi Fitness znovu nepřeposílal.
 */
class CommuteService : Service() {

    companion object {
        private const val TAG = "Odjezdy"
        private const val ID_RUNNING = 10
        private const val ID_WATCH_BASE = 20
        private const val INTERVAL_MS = 60_000L
        const val ACTION_STOP = "cz.hodinky.odjezdy.COMMUTE_STOP"
        const val ID_SKIPPED = 15

        /** Ukončí hlídání (např. po „Přeskočit dnes“). */
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, CommuteService::class.java))
        }

        fun skipTodayAction(ctx: Context): Notification.Action {
            val pi = PendingIntent.getBroadcast(
                ctx, 7, Intent(ctx, SkipTodayReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return Notification.Action.Builder(null, "Přeskočit dnes", pi).build()
        }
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
        val notify = NotifyPolicy.State()
        val failures = FailureTracker(3)
        /** Poslední známý stav sledovaného vlaku (pro historii zpoždění). */
        var last: GolemioClient.Departure? = null
        /** Přestup: vlak už odjel, hlídáme ho až do příjezdu na přestup. */
        var departed = false
        var transferRisk: Boolean? = null
        val arrMs: Long? = if (watch.chained) TransferCheck.arrivalMs(watch, targetMs) else null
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
                    // Jednotlivou chybu (např. výpadek sítě) neposíláme, příště to zkusíme znovu.
                    Log.w(TAG, "Hlídání selhalo", e)
                    failed(job, now, e.message ?: e.javaClass.simpleName)
                    false
                }
                if (done || now > job.endMs) {
                    jobs.remove(idx)
                    saveHistory(job)
                    // Notifikace necháváme – zrušení v telefonu by je smazalo i z historie na hodinkách.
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
        if (intent?.action == ACTION_SEND_ONCE && idx >= 0 && prefs.hasWatch(idx)) {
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
        if (idx >= 0 && prefs.hasWatch(idx)) {
            val w = prefs.watch(idx)
            val now = ZonedDateTime.now(CommuteWatch.ZONE)
            var target = w.targetOn(now)
            // Ruční test večer po odjezdu: použij zítřejší vlak.
            if (now.isAfter(target.plusMinutes(w.toleranceMin.toLong()))) target = target.plusDays(1)
            val targetMs = target.toInstant().toEpochMilli()
            val end = maxOf(targetMs + 90 * 60_000L, (TransferCheck.arrivalMs(w, targetMs) ?: 0L) + 45 * 60_000L)
            jobs[idx] = Job(w, targetMs, end)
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

    private fun saveHistory(job: Job) {
        val t = job.last ?: return
        runCatching {
            val date = java.time.Instant.ofEpochMilli(job.targetMs).atZone(CommuteWatch.ZONE).toLocalDate()
            History.save(this, job.watch.index, History.Ride(date, NotifyPolicy.delayOf(t), t.canceled, t.delayKnown))
        }
    }

    /** Zapíše chybu; po 3 chybách za sebou jednou varuje (ticho by vypadalo jako „vlak jede včas“). */
    private fun failed(job: Job, now: Long, error: String) {
        Health.fail(this, job.watch.index, now, error)
        if (job.failures.onFailure()) {
            post(
                job.watch.index, "Odjezdy: nedaří se načíst data",
                "${job.watch.label}: ${job.failures.streak}× po sobě selhalo načtení odjezdů ($error). " +
                    "Hlídám dál podle jízdního řádu, zpoždění nemusí být přesné.",
            )
        }
    }

    /** Vrací true, když je hlídání hotové. */
    private fun refresh(job: Job, now: Long): Boolean {
        if (job.departed) return rideToTransfer(job, now)
        val raw = runCatching { CommuteWindow.board(prefs.apiKey, job.watch, job.targetMs, now) }
        raw.exceptionOrNull()?.let { failed(job, now, it.message ?: it.javaClass.simpleName) } ?: run {
            job.failures.onSuccess()
            Health.ok(this, job.watch.index, now)
        }
        val board = CommuteTrains.withWatched(this, prefs.apiKey, job.watch, job.targetMs,
            raw.getOrElse { GolemioClient.Board(emptyList(), emptyList()) })
        // Mimořádnosti PID pro sledované linky (např. S9) – přidáme k textům z tabule odjezdů.
        val lines = job.watch.lines.ifEmpty {
            board.departures.filter { job.watch.matches(it) }.map { it.line }.distinct()
        }
        val alerts = PidAlerts.forLines(lines, now)
        val withAlerts = board.copy(infotexts = (alerts + board.infotexts).distinct())
        val r = CommuteFormatter.format(job.watch, now, job.targetMs, withAlerts, job.seen)
        val picked = CommuteFormatter.pick(job.watch, job.targetMs, board.departures)
        if (picked != null) {
            job.seen = true
            job.last = picked
        }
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
        if (r.finished) {
            if (job.arrMs == null || picked?.canceled == true) return true
            job.departed = true
            return rideToTransfer(job, now)
        }
        if (job.arrMs != null && picked != null && !picked.canceled) checkTransfer(job, now, NotifyPolicy.delayOf(picked))
        if (NotifyPolicy(prefs.reminderMin, prefs.delayStepMin, prefs.repostEachTime).decide(job.notify, picked, now, job.watch.walkMin)) post(job.watch.index, r.title, r.body)
        return false
    }

    /** Po odjezdu: zpoždění z polohy vlaku, kontrola přestupu; hotovo po příjezdu. */
    private fun rideToTransfer(job: Job, now: Long): Boolean {
        val arr = job.arrMs ?: return true
        val last = job.last
        var delay = last?.let { NotifyPolicy.delayOf(it) } ?: 0
        last?.tripId?.let { id ->
            runCatching { cz.hodinky.odjezdy.route.Live.trip(prefs.apiKey, id) }.getOrNull()?.delaySec?.let { delay = Math.round(it / 60.0).toInt() }
        }
        if (now > arr + (delay.coerceAtLeast(0) + 3) * 60_000L) return true
        checkTransfer(job, now, delay)
        return false
    }

    /** Upozorní (jednou), když se přestup kvůli zpoždění nestihne, a znovu, když se to zlepší. */
    private fun checkTransfer(job: Job, now: Long, delayMin: Int) {
        val arr = job.arrMs ?: return
        val w = job.watch
        if (!prefs.hasWatch(w.nextWatch)) return
        val next = prefs.watch(w.nextWatch)
        var dep = TransferCheck.nextDepartureMs(next, arr)
        var risk = TransferCheck.marginMin(arr, delayMin, w.transferMin, dep) < 0
        var nextLine = next.lines.firstOrNull() ?: "spoj"
        var alt: GolemioClient.Departure? = null
        if (risk) {
            // Možná má zpoždění i navazující spoj – podíváme se na jeho tabuli a hledáme náhradu.
            val board = runCatching { CommuteWindow.board(prefs.apiKey, next, dep, now, extraAfterMin = 90) }.getOrNull()
            if (board != null) {
                CommuteFormatter.pick(next, dep, board.departures)?.let { conn ->
                    nextLine = conn.line
                    if (!conn.canceled) {
                        dep = conn.timeMs
                        risk = TransferCheck.marginMin(arr, delayMin, w.transferMin, dep) < 0
                    }
                }
                val ready = arr + (delayMin.coerceAtLeast(0) + w.transferMin) * 60_000L
                alt = board.departures.filter { next.matches(it) && !it.canceled && it.timeMs >= ready }.minByOrNull { it.timeMs }
            }
        }
        if (risk == job.transferRisk) return
        val before = job.transferRisk
        job.transferRisk = risk
        if (risk) {
            val (title, body) = TransferCheck.missText(w, next, arr, delayMin, dep, nextLine, alt)
            post(w.index, title, body)
        } else if (before == true) {
            post(w.index, "Přestup ${next.stopName.ifBlank { next.label }} zase stihneš", "Zpoždění se zmenšilo na +$delayMin min.")
        }
    }

    /** Jednorázové odeslání aktuálního stavu (tlačítko v aplikaci). */
    private fun sendCurrent(idx: Int) {
        val w = prefs.watch(idx)
        val now = System.currentTimeMillis()
        val zNow = ZonedDateTime.now(CommuteWatch.ZONE)
        var target = w.targetOn(zNow)
        if (zNow.isAfter(target.plusMinutes(w.toleranceMin.toLong()))) target = target.plusDays(1)
        val targetMs = target.toInstant().toEpochMilli()
        val board = CommuteTrains.withWatched(this, prefs.apiKey, w, targetMs,
            runCatching { CommuteWindow.board(prefs.apiKey, w, targetMs, now) }.getOrElse { GolemioClient.Board(emptyList(), emptyList()) })
        val lines = w.lines.ifEmpty { board.departures.filter { w.matches(it) }.map { it.line }.distinct() }
        val withAlerts = board.copy(infotexts = (PidAlerts.forLines(lines, now) + board.infotexts).distinct())
        val r = CommuteFormatter.format(w, now, targetMs, withAlerts, false)
        post(idx, r.title, r.body)
    }

    /** Pošle novou notifikaci (Mi Fitness ji přepošle na hodinky a ty zavibrují). */
    private fun post(watchIndex: Int, title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java)!!
        // Každá zpráva má vlastní id, aby předchozí zůstaly v seznamu oznámení na hodinkách.
        // Volitelně jedna zpráva na spoj, která se přepisuje (v historii hodinek pak zůstane jen poslední).
        val id = if (prefs.singleMessage) ID_WATCH_BASE + 1000 + watchIndex
        else ID_WATCH_BASE + 100_000 + ((System.currentTimeMillis() / 1000) % 100_000).toInt()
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
            .setCategory(Notification.CATEGORY_REMINDER)
            .addAction(skipTodayAction(this))
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .build()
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
            .addAction(skipTodayAction(this))
            .build()
    }
}
