package cz.hodinky.odjezdy.route

import android.content.Context
import cz.hodinky.odjezdy.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * Stažení a uložení jízdního řádu PID (připravuje ho GitHub každé ráno).
 * Drží jednu načtenou instanci v paměti.
 */
object TimetableStore {
    private const val FALLBACK_REPO = "maverickradek-lgtm/odjezdy-hodinky"
    private const val MAX_AGE_MS = 20L * 3600_000

    @Volatile private var cached: Timetable? = null
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.filesDir, "timetable.bin.gz")

    private fun url(): String {
        val repo = BuildConfig.UPDATE_REPO.ifBlank { FALLBACK_REPO }
        return "https://github.com/$repo/releases/download/timetable/timetable.bin.gz"
    }

    fun loadedOrNull(): Timetable? = cached

    /** Vrátí jízdní řád; když je starý nebo chybí, stáhne nový. Volat mimo hlavní vlákno. */
    fun get(ctx: Context, forceDownload: Boolean = false): Timetable = synchronized(lock) {
        val f = file(ctx)
        val stale = !f.exists() || System.currentTimeMillis() - f.lastModified() > MAX_AGE_MS
        if (forceDownload || stale) {
            try {
                download(f)
                cached = null
            } catch (e: Exception) {
                if (!f.exists()) throw RuntimeException("Jízdní řád se nepodařilo stáhnout: ${e.message}", e)
            }
        }
        cached?.let { c ->
            // Jízdní řád pokrývá 14 dní; když dnešek vypadl z rozsahu, nech ho znovu stáhnout příště.
            if (LocalDate.now().toEpochDay() - c.baseDate.toEpochDay() < c.days) return c
        }
        val t = f.inputStream().use { Timetable.read(it) }
        cached = t
        t
    }

    private fun download(target: File) {
        var u = URL(url())
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = u.openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = false
            val code = conn.responseCode
            if (code in 300..399 && hops < 5) {
                u = URL(u, conn.getHeaderField("Location")); conn.disconnect(); hops++; continue
            }
            if (code != 200) { conn.disconnect(); throw RuntimeException("HTTP $code") }
            break
        }
        val tmp = File(target.parentFile, target.name + ".part")
        try {
            conn.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
        } finally { conn.disconnect() }
        // Ověř, že jde načíst, než přepíšeš starý.
        tmp.inputStream().use { Timetable.read(it) }
        if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
    }
}
