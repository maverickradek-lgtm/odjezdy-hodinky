package cz.hodinky.odjezdy

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object LocationHelper {
    /**
     * Zjistí aktuální polohu (blokuje, volat mimo hlavní vlákno).
     * Zkouší postupně fused → GPS → síť (každý zdroj s vlastním časovým limitem),
     * při neúspěchu vrátí nejčerstvější poslední známou polohu (max. 10 min starou).
     */
    @SuppressLint("MissingPermission")
    fun getLocation(ctx: Context, totalTimeoutMs: Long = 25000): Location? {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val enabled = lm.getProviders(true)
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { it in enabled }

        val deadline = System.currentTimeMillis() + totalTimeoutMs
        for ((i, provider) in providers.withIndex()) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) break
            // První zdroj dostane polovinu času, ostatní si rozdělí zbytek.
            val budget = if (i == 0 && providers.size > 1) left / 2 else left / (providers.size - i)
            current(ctx, lm, provider, budget)?.let { return it }
        }

        val maxAge = System.currentTimeMillis() - 10 * 60_000
        return enabled.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { it.time >= maxAge }
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private fun current(ctx: Context, lm: LocationManager, provider: String, timeoutMs: Long): Location? {
        val latch = CountDownLatch(1)
        var result: Location? = null
        val cancel = CancellationSignal()
        val callback = java.util.function.Consumer<Location?> { loc ->
            result = loc
            latch.countDown()
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val req = LocationRequest.Builder(0)
                    .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setDurationMillis(timeoutMs.coerceAtLeast(1000))
                    .build()
                lm.getCurrentLocation(provider, req, cancel, ctx.mainExecutor, callback)
            } else {
                lm.getCurrentLocation(provider, cancel, ctx.mainExecutor, callback)
            }
        } catch (e: Exception) {
            return null
        }
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) cancel.cancel()
        return result
    }
}
