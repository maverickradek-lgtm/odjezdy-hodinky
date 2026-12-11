package cz.hodinky.odjezdy

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Aktualizace přes internet: aplikace se podívá na poslední „release“ na GitHubu
 * (sestavuje ho GitHub Actions po každé změně) a novější APK nainstaluje.
 * Od Androidu 12 se aplikace může aktualizovat bez potvrzení, pokud ji naposledy nainstalovala ona sama
 * (oprávnění UPDATE_PACKAGES_WITHOUT_USER_ACTION). Jinak systém potvrzení vyžádá.
 */
object UpdateChecker {
    data class Release(val versionCode: Int, val name: String, val apkUrl: String, val notes: String)

    fun isConfigured() = BuildConfig.UPDATE_REPO.isNotBlank()

    /** Vrátí novější verzi, nebo null. Volat mimo hlavní vlákno. */
    fun check(): Release? {
        if (!isConfigured()) return null
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode != 200) throw RuntimeException("GitHub HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            // Tag má tvar "build-<versionCode>".
            val code = json.optString("tag_name").substringAfter("build-").toIntOrNull() ?: return null
            if (code <= BuildConfig.VERSION_CODE) return null
            val assets = json.optJSONArray("assets") ?: return null
            var url: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url")
            }
            return url?.let { Release(code, json.optString("name"), it, json.optString("body")) }
        } finally {
            conn.disconnect()
        }
    }

    /** Stáhne APK a předá ho systémovému instalátoru. Volat mimo hlavní vlákno. */
    fun downloadAndInstall(ctx: Context, r: Release, progress: (Int) -> Unit = {}, background: Boolean = false) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            var conn = URL(r.apkUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            // GitHub přesměrovává na jiný host – sledujeme ručně.
            var hops = 0
            while (conn.responseCode in 300..399 && hops++ < 5) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                conn = URL(loc).openConnection() as HttpURLConnection
            }
            if (conn.responseCode != 200) throw RuntimeException("Stažení selhalo: HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                session.openWrite("app.apk", 0, if (total > 0) total else -1).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress((done * 100 / total).toInt())
                    }
                    session.fsync(out)
                }
            }
            conn.disconnect()
            val pi = PendingIntent.getBroadcast(
                ctx, sessionId, Intent(ctx, InstallResultReceiver::class.java)
                    .putExtra(InstallResultReceiver.EXTRA_BACKGROUND, background)
                    .putExtra(InstallResultReceiver.EXTRA_NAME, r.name),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            session.commit(pi.intentSender)
        }
    }
}

/** Výsledek instalace: když systém chce potvrzení uživatele, ukážeme mu ho. */
class InstallResultReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_BACKGROUND = "bg"
        const val EXTRA_NAME = "name"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.getBooleanExtra(EXTRA_BACKGROUND, false)) {
                    // Na pozadí nelze otevřít okno – nabídni instalaci tichou notifikací.
                    DepartureService.ensureChannels(context)
                    val pi = android.app.PendingIntent.getActivity(context, 77, confirm, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                    val n = android.app.Notification.Builder(context, "running")
                        .setSmallIcon(R.drawable.ic_tram)
                        .setContentTitle("Nová verze aplikace je připravená")
                        .setContentText("Klepni pro instalaci ${intent.getStringExtra(EXTRA_NAME) ?: ""}")
                        .setContentIntent(pi)
                        .setAutoCancel(true)
                        .build()
                    context.getSystemService(android.app.NotificationManager::class.java)?.notify(77, n)
                } else {
                    context.startActivity(confirm)
                }
            }
            else -> {}
        }
    }
}
