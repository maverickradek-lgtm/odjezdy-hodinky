package cz.hodinky.odjezdy

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import kotlin.concurrent.thread

/** Poslední stav pro widget (aby se dal vykreslit i bez sítě). */
object WidgetCache {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)

    data class Snapshot(
        val label: String, val route: String, val line: String,
        val schedMs: Long, val realMs: Long, val delayMin: Int, val delayKnown: Boolean,
        val canceled: Boolean, val platform: String, val alert: String, val hasTrain: Boolean,
        val updatedMs: Long,
    )

    fun save(ctx: Context, s: CommuteStatus) {
        val t = s.train
        sp(ctx).edit()
            .putString("label", s.watch.label + (CommuteScheduler.todayOff(Prefs(ctx))?.let { " · dnes nehlídám" } ?: ""))
            .putString("route", s.train?.headsign ?: "")
            .putString("line", t?.line ?: s.watch.lines.firstOrNull() ?: "")
            .putLong("sched", t?.scheduledMs ?: s.targetMs)
            .putLong("real", t?.timeMs ?: s.targetMs)
            .putInt("delay", s.delayMin)
            .putBoolean("known", t?.delayKnown ?: false)
            .putBoolean("canceled", t?.canceled ?: false)
            .putString("platform", t?.platform ?: "")
            .putString("alert", s.alerts.firstOrNull() ?: "")
            .putBoolean("hasTrain", t != null)
            .putLong("updated", s.updatedMs)
            .apply()
        WidgetProvider.refreshAll(ctx)
    }

    fun load(ctx: Context): Snapshot? {
        val p = sp(ctx)
        if (!p.contains("updated")) return null
        return Snapshot(
            p.getString("label", "") ?: "", p.getString("route", "") ?: "", p.getString("line", "") ?: "",
            p.getLong("sched", 0), p.getLong("real", 0), p.getInt("delay", 0), p.getBoolean("known", false),
            p.getBoolean("canceled", false), p.getString("platform", "") ?: "", p.getString("alert", "") ?: "",
            p.getBoolean("hasTrain", false), p.getLong("updated", 0),
        )
    }
}

class WidgetProvider : AppWidgetProvider() {

    companion object {
        fun refreshAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, WidgetProvider::class.java))
            if (ids.isNotEmpty()) render(ctx, mgr, ids)
        }

        private fun hm(ms: Long) =
            Instant.ofEpochMilli(ms).atZone(CommuteWatch.ZONE).toLocalTime().format(CommuteWatch.HHMM)

        private fun render(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val s = WidgetCache.load(ctx)
            val rv = RemoteViews(ctx.packageName, R.layout.widget_commute)
            val now = System.currentTimeMillis()
            if (s == null) {
                rv.setTextViewText(R.id.w_header, "ODJEZDY")
                rv.setTextViewText(R.id.w_time, "--:--")
                rv.setTextViewText(R.id.w_route, "Otevři aplikaci a nastav vlaky")
                rv.setViewVisibility(R.id.w_sched, View.GONE)
                rv.setViewVisibility(R.id.w_delay, View.GONE)
                rv.setViewVisibility(R.id.w_alert_row, View.GONE)
            } else {
                val mins = ((s.realMs - now) / 60_000).toInt()
                val inText = when {
                    s.canceled -> "ZRUŠEN"
                    mins > 90 -> "V ${hm(s.realMs)}"
                    mins > 0 -> "ZA $mins MIN"
                    else -> "ODJÍŽDÍ"
                }
                rv.setTextViewText(R.id.w_header, "${s.label.uppercase()} · $inText")
                rv.setTextViewText(R.id.w_line, s.line.ifBlank { "vlak" })
                rv.setTextViewText(R.id.w_time, hm(s.realMs))
                if (s.delayMin >= 1 && !s.canceled) {
                    val sched = SpannableString(hm(s.schedMs))
                    sched.setSpan(StrikethroughSpan(), 0, sched.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    rv.setTextViewText(R.id.w_sched, sched)
                    rv.setViewVisibility(R.id.w_sched, View.VISIBLE)
                    rv.setTextViewText(R.id.w_delay, "+${s.delayMin}")
                    rv.setViewVisibility(R.id.w_delay, View.VISIBLE)
                } else {
                    rv.setViewVisibility(R.id.w_sched, View.GONE)
                    rv.setViewVisibility(R.id.w_delay, View.GONE)
                }
                rv.setTextViewText(R.id.w_platform, if (s.platform.isNotBlank()) "kolej ${s.platform}" else "")
                val route = s.route.ifBlank { if (s.hasTrain) "" else "podle jízdního řádu" }
                rv.setTextViewText(R.id.w_route, route)
                if (s.alert.isNotBlank()) {
                    rv.setTextViewText(R.id.w_alert, s.alert)
                    rv.setViewVisibility(R.id.w_alert_row, View.VISIBLE)
                } else rv.setViewVisibility(R.id.w_alert_row, View.GONE)
            }
            applyStyle(rv, Prefs(ctx).widgetStyle)
            rv.setOnClickPendingIntent(R.id.w_root, openApp(ctx, MainActivity.TAB_HOME, 1))
            rv.setOnClickPendingIntent(R.id.w_detail, openApp(ctx, MainActivity.TAB_HOME, 2))
            rv.setOnClickPendingIntent(R.id.w_search, openApp(ctx, MainActivity.TAB_SEARCH, 3))
            mgr.updateAppWidget(ids, rv)
        }

        private class Style(
            val bg: Int, val btn: Int, val alertBg: Int,
            val ink: Int, val soft: Int, val alertInk: Int, val alertIcon: Int, val btnInk: Int,
        )

        private fun styleOf(name: String) = when (name) {
            "dark" -> Style(R.drawable.widget_bg_dark, R.drawable.btn_dark, R.drawable.alert_bg_dark,
                0xFFE8EEF5.toInt(), 0xFF9AA8B8.toInt(), 0xFFF3D592.toInt(), 0xFFF2B440.toInt(), 0xFFE8EEF5.toInt())
            "clear" -> Style(R.drawable.widget_bg_clear, R.drawable.btn_clear, R.drawable.alert_bg_clear,
                0xFFFFFFFF.toInt(), 0xFFD5DDE6.toInt(), 0xFFFFE7A8.toInt(), 0xFFF2B440.toInt(), 0xFFFFFFFF.toInt())
            else -> Style(R.drawable.widget_bg, R.drawable.btn_light, R.drawable.alert_bg,
                0xFF0F1B2D.toInt(), 0xFF4A5868.toInt(), 0xFF5C3D00.toInt(), 0xFF8A5A00.toInt(), 0xFF0F1B2D.toInt())
        }

        private fun applyStyle(rv: RemoteViews, name: String) {
            val st = styleOf(name)
            rv.setInt(R.id.w_root, "setBackgroundResource", st.bg)
            rv.setInt(R.id.w_detail, "setBackgroundResource", st.btn)
            rv.setInt(R.id.w_alert_row, "setBackgroundResource", st.alertBg)
            rv.setTextColor(R.id.w_detail, st.btnInk)
            rv.setTextColor(R.id.w_time, st.ink)
            rv.setTextColor(R.id.w_route, st.ink)
            rv.setTextColor(R.id.w_header, st.soft)
            rv.setTextColor(R.id.w_platform, st.soft)
            rv.setTextColor(R.id.w_sched, st.soft)
            rv.setTextColor(R.id.w_alert, st.alertInk)
            rv.setTextColor(R.id.w_alert_icon, st.alertIcon)
        }

        private fun openApp(ctx: Context, tab: String, req: Int): PendingIntent =
            PendingIntent.getActivity(
                ctx, req,
                Intent(ctx, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_TAB, tab)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(context, mgr, ids)
        // Na pozadí stáhni čerstvá data (systém volá onUpdate zhruba každých 30 min).
        if (Prefs(context).apiKey.isBlank()) return
        val pending = goAsync()
        thread {
            try { CommuteRepository.loadCurrent(context) } catch (_: Exception) {
            } finally { pending.finish() }
        }
    }
}
