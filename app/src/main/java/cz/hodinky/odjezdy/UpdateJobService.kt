package cz.hodinky.odjezdy

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.time.Duration
import java.time.ZonedDateTime
import kotlin.concurrent.thread

/**
 * Automatická aktualizace na pozadí: zhruba každých 6 hodin zkontroluje GitHub a novou verzi
 * nainstaluje bez potvrzení (pokud to systém dovolí). Nikdy během hlídání vlaku ani těsně před ním.
 */
class UpdateJobService : JobService() {

    companion object {
        private const val JOB_ID = 4711
        private const val TAG = "Odjezdy"

        fun schedule(ctx: Context) {
            try { doSchedule(ctx) } catch (e: Exception) { Log.w(TAG, "Plánování aktualizací selhalo", e) }
        }

        private fun doSchedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (!Prefs(ctx).autoUpdate || !UpdateChecker.isConfigured()) { js.cancel(JOB_ID); return }
            if (js.getPendingJob(JOB_ID) != null) return
            js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(ctx, UpdateJobService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(6 * 3600_000L, 60 * 60_000L)
                    .setPersisted(true)
                    .build()
            )
        }

        /** Je teď vhodná chvíle (neběží hlídání a další nezačne do 90 minut)? */
        fun quietNow(ctx: Context): Boolean {
            val prefs = Prefs(ctx)
            if (CommuteScheduler.activeNow(prefs).isNotEmpty()) return false
            val next = CommuteScheduler.next(prefs) ?: return true
            return Duration.between(ZonedDateTime.now(CommuteWatch.ZONE), next.startAt).toMinutes() > 90
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            try {
                if (quietNow(this)) {
                    val r = UpdateChecker.check()
                    if (r != null) {
                        Log.i(TAG, "Automatická aktualizace na ${r.name}")
                        UpdateChecker.downloadAndInstall(this, r, background = true)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Automatická aktualizace selhala", e)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}
