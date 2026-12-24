package com.phenoguard.app.workers

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.domain.classify.RiskHistory
import com.phenoguard.app.domain.classify.UsageClassifier
import com.phenoguard.app.domain.evaluators.BaselineEvaluator
import com.phenoguard.app.domain.extractor.BehavioralFeatureExtractor
import com.phenoguard.app.domain.risk.AppRiskClassifier
import com.phenoguard.app.ml.TFLiteRiskClassifier
import com.phenoguard.app.ml.XAIEngine
import com.phenoguard.app.data.collector.PostureMonitor
import com.phenoguard.app.ml.MlFeatureBuilder
import com.phenoguard.app.ml.MlRiskClassifier
import com.phenoguard.app.ml.RiskExplainer
import com.phenoguard.app.widget.PhenoGuardWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Strategic Add-on 3: Smart Battery & Doze Mode Guard.
 * Scheduled via WorkManager to run periodically (every 1-2 hours) with battery-not-low constraints.
 * Replaces battery-draining continuous background services and prevents OS process kills.
 */
class UsageAnalysisWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        Log.d(TAG, "Starting periodic UsageAnalysisWorker execution...")

        val statsHelper = UsageStatsHelper(context)
        if (!statsHelper.hasUsageStatsPermission()) {
            Log.w(TAG, "UsageStats permission not granted. Skipping analysis.")
            return@withContext Result.success()
        }

        try {
            val now = System.currentTimeMillis()
            // A record dated "today" must contain today's usage only. A rolling
            // 24h window made yesterday's minutes survive midnight and kept the
            // 7-day chart from advancing correctly.
            val dayStart = statsHelper.startOfToday()

            // 1. Fetch raw events for the current local day
            val rawEvents = statsHelper.queryRawEvents(dayStart, now)
            val screenTimeMinutes = statsHelper.queryTotalScreenTimeMinutes(dayStart, now)

            // 2. Extract behavioral feature vectors
            val features = BehavioralFeatureExtractor.extractFeatures(
                events = rawEvents,
                totalScreenTimeMinutes = screenTimeMinutes,
                targetDateTimestamp = now
            )

            // 3. On-Device TFLite ML inference
            val classifier = TFLiteRiskClassifier(context)
            val mlResult = classifier.classify(features)

            // 4. Explainable AI breakdown
            val xai = XAIEngine.explain(features, mlResult)
            val primaryDriver = xai.attributions.firstOrNull { it.isPrimaryDriver }?.featureName ?: "Balanced"

            // 5. Baseline rule comparison
            val baselineFlagged = BaselineEvaluator.evaluate(features)

            // 6. Save to local Room Database
            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val dateStr = dateFormat.format(Date(now))

            val record = UsageRecordEntity(
                dateString = dateStr,
                timestamp = now,
                lateNightRatio = features.lateNightRatio,
                appSwitchVelocity = features.appSwitchVelocity,
                sessionRestartFrequency = features.sessionRestartFrequency,
                totalScreenTimeMinutes = features.totalScreenTimeMinutes,
                totalInteractionCount = features.totalInteractionCount,
                predictedRiskTier = mlResult.predictedTier.tierIndex,
                riskProbabilityPercent = mlResult.riskProbabilityPercent,
                primaryDriverFeature = primaryDriver,
                isBaselineFlagged = baselineFlagged,
                isDemoRecord = false
            )

            val db = AppDatabase.getInstance(context)
            db.usageMetricsDao().insertOrUpdateRecord(record)
            classifier.close()

            // Module 2: record the four-level verdict from today's real usage
            // so the 3+ consecutive risky days rule also works without pairing.
            // Also runs the 8-feature TFLite MLP + XAI alongside the rule baseline.
            runCatching {
                val snapshot = statsHelper.usageSnapshot(statsHelper.startOfToday(), now, appLimit = 30)
                val restricted = RestrictedApps.all(context)
                val risks = snapshot.apps.map { agg ->
                    AppRiskClassifier.assess(
                        packageName = agg.packageName,
                        label = statsHelper.appLabel(agg.packageName),
                        minutes = (agg.totalTimeForegroundMillis / 60_000L).toInt(),
                        nightMinutes = (agg.nightMillis / 60_000L).toInt(),
                        launches = agg.launchCount,
                        restrictedPackages = restricted,
                        midnightMinutes = (agg.midnightMillis / 60_000L).toInt()
                    )
                }
                val totalMinutes = (snapshot.screenTimeMillis / 60_000L).toInt()
                val riskyStreak = RiskHistory.riskyStreakDays(context)
                val ruleVerdict = UsageClassifier.classify(
                    totalMinutes = totalMinutes,
                    nightMinutes = risks.sumOf { it.nightMinutes },
                    risks = risks,
                    restrictedPackages = restricted,
                    riskyDays = riskyStreak,
                    midnightMinutes = risks.sumOf { it.midnightMinutes },
                    launchCounts = snapshot.apps.associate { it.packageName to it.launchCount }
                )

                // Optional posture sample (only when screen interactive + eligible app + permission).
                runCatching { PostureMonitor.sampleIfEligible(context) }
                val slouchScore = runCatching { db.postureDao().averageSlouch(dayStart, now) ?: 0f }.getOrDefault(0f)

                val mlClassifier = MlRiskClassifier(context)
                val features8 = MlFeatureBuilder.build(
                    totalMinutes = totalMinutes,
                    risks = risks,
                    snapshot = snapshot,
                    riskyStreak = riskyStreak,
                    slouchScore = slouchScore
                )
                val mlResult = mlClassifier.classify(features8)
                val drivers = RiskExplainer.explainTopDrivers(features8, mlClassifier, topK = 3)
                val driverLabels = RiskExplainer.formatDrivers(drivers)
                Log.i(TAG, "Rule verdict=${ruleVerdict.status.name} ML verdict=${mlResult.verdict} " +
                    "conf=${mlResult.confidencePercent}% latencyUs=${mlResult.inferenceLatencyMicros} drivers=$driverLabels")
                mlClassifier.close()

                val finalStatus = com.phenoguard.app.domain.classify.UsageStatus.fromName(mlResult.verdict)
                // Keep rule baseline available for comparison; use ML verdict as primary when present.
                RiskHistory.recordToday(context, finalStatus)
            }

            PhenoGuardWidget.updateAll(context)

            Log.d(TAG, "Periodic usage analysis completed successfully for $dateStr. Rule baseline recorded; ML pipeline ran alongside legacy tier model.")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Error running usage analysis worker", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "UsageAnalysisWorker"
    }
}



