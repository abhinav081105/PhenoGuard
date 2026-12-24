package com.phenoguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.phenoguard.app.domain.model.BehavioralFeatures
import com.phenoguard.app.domain.model.RiskTier

/**
 * Encrypted/Local Room SQLite entity storing daily aggregated behavioral vectors and ML risk scores.
 * 100% on-device: zero external network sync.
 */
@Entity(tableName = "daily_usage_records")
data class UsageRecordEntity(
    @PrimaryKey
    val dateString: String, // e.g. "2026-09-03"

    val timestamp: Long,
    val lateNightRatio: Float,
    val appSwitchVelocity: Float,
    val sessionRestartFrequency: Float,
    val totalScreenTimeMinutes: Int,
    val totalInteractionCount: Int,

    // ML On-Device Output
    val predictedRiskTier: Int, // 0: HEALTHY, 1: PROBLEMATIC, 2: HIGH_CONCERN
    val riskProbabilityPercent: Int, // 0 to 100
    val primaryDriverFeature: String, // "Late-Night", "App Switching", "Restart Loops"
    val isBaselineFlagged: Boolean, // Rule-based baseline: screenTime > 180 min

    // Flag for whether this record is synthetic/demo generated
    val isDemoRecord: Boolean = false
) {
    fun toBehavioralFeatures(): BehavioralFeatures {
        return BehavioralFeatures(
            lateNightRatio = lateNightRatio,
            appSwitchVelocity = appSwitchVelocity,
            sessionRestartFrequency = sessionRestartFrequency,
            totalScreenTimeMinutes = totalScreenTimeMinutes,
            totalInteractionCount = totalInteractionCount,
            timestamp = timestamp
        )
    }

    fun getRiskTier(): RiskTier = RiskTier.fromIndex(predictedRiskTier)
}
