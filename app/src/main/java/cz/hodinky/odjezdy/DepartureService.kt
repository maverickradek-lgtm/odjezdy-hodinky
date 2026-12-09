package cz.hodinky.odjezdy

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log

/**
 * Služba na popředí: po spuštění po dobu N minut každých X sekund zjistí polohu,
 * najde nejbližší zastávky, stáhne odjezdy a vystaví notifikaci, kterou Mi Fitness pošle na hodinky.
 */
class DepartureService : Service() {

    companion object {
        const val ACTION_STOP = "cz.hodinky.odjezdy.STOP"
        private const val CH_RUNNING = "running"
        private const val CH_WATCH = "watch"
        private const val ID_RUNNING = 1
        private const val ID_WATCH = 2
        private const val TAG = "Odjezdy"

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DepartureService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DepartureService::class.java).setAction(ACTION_STOP))
        }

        fun hasLocationPermission(ctx: Context) =
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)!!
            nm.createNotificationChannel(
                NotificationChannel(CH_RUNNING, "Běžící obnovování", NotificationManager.IMPORTANCE_MIN)
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_WATCH, "Odjezdy (pro hodinky)", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Tuto notifikaci přeposílá Mi Fitness na hodinky"
                }
            )
        }
    }

    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var prefs: Prefs
    @Volatile private var endTimeMs = 0L
    private var lastStops: List<StopsRepository.NearbyStop> = emptyList()
    private var lastLat = Double.NaN
    private var lastLon = Double.NaN

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            if (System.currentTimeMillis() < endTimeMs) {
                handler.postDelayed(this, prefs.intervalSec.coerceAtLeast(20) * 1000L)
            } else {
                stopSelf()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        ensureChannels(this)
        thread = HandlerThread("odjezdy").also { it.start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!hasLocationPermission(this)) {
            // Bez oprávnění k poloze nejde službu s typem "location" spustit.
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(ID_RUNNING, runningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        endTimeMs = System.currentTimeMillis() + prefs.durationMin.coerceAtLeast(1) * 60_000L
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    private fun refresh() {
        val text = try {
            if (StopsRepository.isStale(this)) {
                try {
                    StopsRepository.download(this)
                } catch (e: Exception) {
                    if (!StopsRepository.isDownloaded(this)) throw e
                    Log.w(TAG, "Aktualizace zastávek selhala, používám starý seznam", e)
                }
            }
            val loc = LocationHelper.getLocation(this)
                ?: throw RuntimeException("Nepodařilo se zjistit polohu")
            // Zastávky přepočítáme, jen když se člověk posunul o víc než 50 m.
            if (lastStops.isEmpty() || lastLat.isNaN() ||
                StopsRepository.distanceM(lastLat, lastLon, loc.latitude, loc.longitude) > 50
            ) {
                lastStops = StopsRepository.nearest(this, loc.latitude, loc.longitude, prefs.radius, prefs.maxStops)
                    // Nic v okruhu? Vezmi aspoň nejbližší zastávku do 2 km.
                    .ifEmpty { StopsRepository.nearest(this, loc.latitude, loc.longitude, 2000, 1) }
                lastLat = loc.latitude
                lastLon = loc.longitude
            }
            val ids = lastStops.flatMap { it.ids }
            val deps = if (ids.isEmpty()) emptyList() else GolemioClient.departures(prefs.apiKey, ids)
            Formatter.format(System.currentTimeMillis(), lastStops, deps, prefs)
        } catch (e: Exception) {
            Log.w(TAG, "Obnovení selhalo", e)
            Formatter.Text("Odjezdy: chyba", e.message ?: e.javaClass.simpleName)
        }
        prefs.lastText = "${text.title}\n${text.body}"
        postWatchNotification(text)
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun runningNotification(): Notification {
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, DepartureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CH_RUNNING)
            .setSmallIcon(R.drawable.ic_tram)
            .setContentTitle("Odjezdy se obnovují")
            .setContentText("Po dobu ${prefs.durationMin} min")
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Zastavit", stopPi).build())
            .build()
    }

    private fun postWatchNotification(text: Formatter.Text) {
        val nm = getSystemService(NotificationManager::class.java)!!
        val firstLine = text.body.lineSequence().drop(1).firstOrNull() ?: text.body
        val n = Notification.Builder(this, CH_WATCH)
            .setSmallIcon(R.drawable.ic_tram)
            .setContentTitle(text.title)
            .setContentText(firstLine)
            .setStyle(Notification.BigTextStyle().bigText(text.body))
            .setContentIntent(openAppIntent())
            .setCategory(Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(!prefs.repostEachTime)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .build()
        // Mi Fitness spolehlivě přeposílá hlavně NOVÉ notifikace, proto ji umíme smazat a poslat znovu.
        if (prefs.repostEachTime) nm.cancel(ID_WATCH)
        nm.notify(ID_WATCH, n)
    }
}
