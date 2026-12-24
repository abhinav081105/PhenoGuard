package com.phenoguard.app.workers

import android.content.Context
import androidx.work.*
import com.phenoguard.app.data.local.settings.WellbeingSettings
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Helper that configures and enqueues the periodic WorkManager task.
 * Runs every 2 hours with battery‑not‑low constraint, respecting Doze mode.
 */
object WorkScheduler {
    private const val UNIQUE_WORK_NAME = "PhenoGuardUsageAnalysis"
    private const val REPEAT_INTERVAL_HOURS = 2L

    private const val UNIQUE_WIND_DOWN_NAME = "PhenoGuardWindDown"
    private const val UNIQUE_DAILY_RESET_NAME = "PhenoGuardDailyReset"

    fun schedulePeriodicWork(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .setRequiresDeviceIdle(false) // Allows execution even when device is idle, WorkManager handles Doze.
            .build()

        val periodicWorkRequest = PeriodicWorkRequestBuilder<UsageAnalysisWorker>(
            REPEAT_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .addTag(UNIQUE_WORK_NAME)
            .build()

        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicWorkRequest
            )
    }

    /**
     * Schedules a one-shot wind-down nudge at the configured bedtime,
     * or cancels it if nudges are disabled / bedtime is off.
     */
    fun scheduleWindDownWork(context: Context) {
        val bedtime = WellbeingSettings.bedtimeMinutes(context)
        val manager = WorkManager.getInstance(context)

        if (!WellbeingSettings.windDownEnabled(context) || bedtime < 0) {
            manager.cancelUniqueWork(UNIQUE_WIND_DOWN_NAME)
            return
        }

        val delayMillis = delayUntilNextBedtime(bedtime)
        val request = OneTimeWorkRequestBuilder<WindDownWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .addTag(UNIQUE_WIND_DOWN_NAME)
            .build()

        manager.enqueueUniqueWork(
            UNIQUE_WIND_DOWN_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun delayUntilNextBedtime(bedtimeMinutes: Int): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance()
        next.set(Calendar.HOUR_OF_DAY, bedtimeMinutes / 60)
        next.set(Calendar.MINUTE, bedtimeMinutes % 60)
        next.set(Calendar.SECOND, 0)
        next.set(Calendar.MILLISECOND, 0)
        if (!next.after(now)) {
            next.add(Calendar.DAY_OF_MONTH, 1)
        }
        return next.timeInMillis - now.timeInMillis
    }

    /**
     * Module 6.3: daily rollover at local midnight. Usage queries already clip
     * to "since midnight"; this job clears per-day cooldowns and re-arms itself
     * so a fresh day starts with clean alert state even if the phone slept
     * through midnight.
     */
    fun scheduleDailyResetWork(context: Context) {
        val now = Calendar.getInstance()
        val nextMidnight = Calendar.getInstance().apply {
            timeInMillis = now.timeInMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, 1)
        }
        val delay = nextMidnight.timeInMillis - now.timeInMillis
        val request = OneTimeWorkRequestBuilder<DailyResetWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(UNIQUE_DAILY_RESET_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_DAILY_RESET_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
