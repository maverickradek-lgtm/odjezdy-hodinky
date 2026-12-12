package cz.hodinky.odjezdy

import android.content.Context

/**
 * Počítá selhání při hlídání. Po [threshold] chybách za sebou řekne, že je čas jednou varovat;
 * další varování až po tom, co data zase jednou přijdou a pak znovu selžou.
 */
class FailureTracker(val threshold: Int = 3) {
    var streak = 0
        private set
    private var warned = false

    fun onSuccess() {
        streak = 0
        warned = false
    }

    /** Vrací true, když se má poslat (jediné) varování. */
    fun onFailure(): Boolean {
        streak++
        if (streak >= threshold && !warned) {
            warned = true
            return true
        }
        return false
    }
}

/** Uložený stav posledního hlídání každého spoje (pro obrazovku Kontrola). */
object Health {
    data class Record(val okMs: Long, val errMs: Long, val error: String)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("health", Context.MODE_PRIVATE)

    fun ok(ctx: Context, watch: Int, nowMs: Long) {
        sp(ctx).edit().putLong("ok_$watch", nowMs).apply()
    }

    fun fail(ctx: Context, watch: Int, nowMs: Long, error: String) {
        sp(ctx).edit().putLong("err_$watch", nowMs).putString("msg_$watch", error).apply()
    }

    fun get(ctx: Context, watch: Int): Record = sp(ctx).let {
        Record(it.getLong("ok_$watch", 0), it.getLong("err_$watch", 0), it.getString("msg_$watch", "") ?: "")
    }
}
