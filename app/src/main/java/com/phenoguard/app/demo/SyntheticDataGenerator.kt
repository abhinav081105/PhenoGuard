package com.phenoguard.app.demo

import android.content.Context
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline Synthetic Data Generator – Demo Suite.
 * Provides four preset behavioural patterns that populate the Room DB with mock records.
 * Used during viva presentations on fresh emulators where real usage history is absent.
 */
object SyntheticDataGenerator {

    private const val DEMO_DAYS = 7L // generate a week of data
    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    /**
     * Clears any previous demo records and inserts a new preset series.
     * @param context Application context for DB access.
     * @param preset One of "healthy", "late_night", "switching", "high_concern".
     */
    fun generate(context: Context, preset: String) {
        val db = AppDatabase.getInstance(context)
        CoroutineScope(Dispatchers.IO).launch {
            // Remove old demo data
            db.usageMetricsDao().clearDemoRecords()

            val now = System.currentTimeMillis()
            val dayMillis = 24 * 60 * 60 * 1000L
            val records = mutableListOf<UsageRecordEntity>()

            for (i in 0 until DEMO_DAYS) {
                val timestamp = now - i * dayMillis
                val dateStr = dateFormatter.format(Date(timestamp))

                val (lateNight, switchVel, restartFreq, screenTime, interactions, tierIdx, prob, driver) = when (preset.lowercase()) {
                    "healthy" -> TripleTriple(0.05f, 0.10f, 0.02f, 120, 50, 0, 20, "Balanced")
                    "late_night" -> TripleTriple(0.70f, 0.20f, 0.10f, 180, 80, 2, 85, "Late-Night Activity")
                    "switching" -> TripleTriple(0.25f, 0.60f, 0.15f, 150, 100, 1, 60, "App Switching Velocity")
                    "high_concern" -> TripleTriple(0.55f, 0.55f, 0.45f, 210, 130, 2, 90, "Combined Factors")
                    else -> TripleTriple(0.05f, 0.10f, 0.02f, 120, 50, 0, 20, "Balanced")
                }

                records.add(
                    UsageRecordEntity(
                        dateString = dateStr,
                        timestamp = timestamp,
                        lateNightRatio = lateNight,
                        appSwitchVelocity = switchVel,
                        sessionRestartFrequency = restartFreq,
                        totalScreenTimeMinutes = screenTime,
                        totalInteractionCount = interactions,
                        predictedRiskTier = tierIdx,
                        riskProbabilityPercent = prob,
                        primaryDriverFeature = driver,
                        isBaselineFlagged = screenTime > 180,
                        isDemoRecord = true
                    )
                )
            }

            db.usageMetricsDao().insertAll(records)
        }
    }

    // Helper data class for brevity
    private data class TripleTriple(
        val lateNight: Float,
        val switchVel: Float,
        val restartFreq: Float,
        val screenTime: Int,
        val interactions: Int,
        val tierIdx: Int,
        val prob: Int,
        val driver: String
    )
}
