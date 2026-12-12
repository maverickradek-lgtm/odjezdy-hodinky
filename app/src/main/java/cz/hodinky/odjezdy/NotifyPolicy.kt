package cz.hodinky.odjezdy

import kotlin.math.abs

/**
 * Rozhodování, kdy poslat zprávu na hodinky (bez závislosti na Androidu, aby šlo testovat).
 * Zpráva jde jen: na začátku hlídání, jednou ~[reminderMin] min před odjezdem a při změně
 * (zrušení, nová/jiná kolej, zpoždění změněné o [delayStepMin]+ min).
 */
class NotifyPolicy(
    val reminderMin: Int = 10,
    val delayStepMin: Int = 3,
    /** false = hlásit jen začátek a připomenutí, ne změny. */
    val reportChanges: Boolean = true,
) {
    /** Co už hodinky ví o jednom hlídaném spoji. */
    class State {
        var posted = false
        var reminded = false
        var lastDelay: Int? = null
        var lastPlatform: String? = null
        var lastCanceled = false
    }

    /** Vrací true, když se má poslat zpráva; zároveň si zapamatuje, co bylo nahlášeno. */
    fun decide(s: State, train: GolemioClient.Departure?, nowMs: Long, walkMin: Int = 0): Boolean {
        if (!s.posted) {
            s.posted = true
            remember(s, train)
            return true
        }
        if (train == null) return false
        val delay = delayOf(train)
        // S nastavenou chůzí se připomíná podle času odchodu, ne odjezdu.
        val minsLeft = (train.timeMs - walkMin * 60_000L - nowMs) / 60_000
        var notify = false
        if (reportChanges) {
            val prevDelay = s.lastDelay
            if (train.canceled != s.lastCanceled) notify = true
            if (!train.platform.isNullOrBlank() && train.platform != s.lastPlatform) notify = true
            if ((train.delayKnown || train.estimateNote != null) && (prevDelay == null || abs(delay - prevDelay) >= delayStepMin)) {
                // Poprvé známé zpoždění hlásíme jen, když je opravdu nějaké.
                if (prevDelay != null || delay >= delayStepMin) notify = true
            }
        }
        if (!s.reminded && !train.canceled && minsLeft in 0..reminderMin.toLong()) {
            s.reminded = true
            notify = true
        }
        if (notify) {
            if (minsLeft <= reminderMin) s.reminded = true
            remember(s, train)
        }
        return notify
    }

    private fun remember(s: State, train: GolemioClient.Departure?) {
        if (train == null) return
        s.lastCanceled = train.canceled
        if (!train.platform.isNullOrBlank()) s.lastPlatform = train.platform
        if (train.delayKnown || train.estimateNote != null) s.lastDelay = delayOf(train)
    }

    companion object {
        fun delayOf(t: GolemioClient.Departure): Int = t.delayMin ?: ((t.timeMs - t.scheduledMs) / 60_000).toInt()
    }
}
