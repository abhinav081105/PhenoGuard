package com.phenoguard.app.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.remote.cloud.ChildSnapshotStore

/**
 * Midnight rollover (module 6.3). Usage queries already start at local midnight;
 * this job clears per-day alert cooldowns and makes sure a fresh day is recorded
 * even when the phone was asleep at midnight.
 */
class DailyResetWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        RestrictedApps.clearDailyCooldowns(context)
        ChildSnapshotStore.clearDailyCooldowns(context)

        // Create today's Room record immediately so the 7-day chart advances
        // instead of waiting up to two hours for the periodic worker.
        WorkManager.getInstance(context).enqueueUniqueWork(
            "PhenoGuardDayRolloverAnalysis",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<UsageAnalysisWorker>().build()
        )

        // A parent must never keep yesterday's child snapshot under today's date.
        if (runCatching { PairingManager.get(context).snapshot().role }
                .getOrDefault(PairingRole.NONE) == PairingRole.PARENT
        ) {
            ChildSnapshotStore.clearForNewDay(context)
        }

        // Re-arm for the next midnight so the rollover keeps running daily.
        WorkScheduler.scheduleDailyResetWork(context)
        Result.success()
    }.getOrDefault(Result.retry())
}
