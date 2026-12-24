package com.phenoguard.app.ml

import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.domain.classify.UsageClassification
import com.phenoguard.app.domain.risk.AppRisk

object MlFeatureBuilder {

    fun build(
        totalMinutes: Int,
        risks: List<AppRisk>,
        snapshot: UsageStatsHelper.UsageSnapshot?,
        riskyStreak: Int,
        slouchScore: Float
    ): FloatArray {
        val total = totalMinutes.coerceAtLeast(0)
        val nightMinutes = risks.sumOf { it.nightMinutes }.coerceAtLeast(0)
        val midnightMinutes = risks.sumOf { it.midnightMinutes }.coerceAtLeast(0)
        val heavyMinutes = risks.filter { isHeavy(it.category.name) }.sumOf { it.minutes }.coerceAtLeast(0)
        val nightRatio = if (total > 0) (nightMinutes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
        val heavyRatio = if (total > 0) (heavyMinutes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
        val switches = (snapshot?.switchVelocityPer10Min ?: 0).coerceAtLeast(0)
        val bounce = (snapshot?.rapidBounceRatio ?: 0f).coerceIn(0f, 1f)
        return floatArrayOf(
            total.toFloat(),
            nightRatio,
            midnightMinutes.toFloat(),
            heavyRatio,
            switches.toFloat(),
            bounce,
            slouchScore.coerceIn(0f, 1f),
            riskyStreak.coerceAtLeast(0).toFloat()
        )
    }

    fun verdictToStatusName(verdict: String): String = when (verdict.uppercase()) {
        "HEALTHY", "GOOD", "RISKY", "NEEDS_ACTION" -> verdict.uppercase()
        else -> "HEALTHY"
    }

    fun isHeavy(categoryName: String): Boolean = categoryName in setOf(
        "SOCIAL", "SHORT_VIDEO", "GAMING", "DATING", "ADULT", "VIDEO"
    )

    fun summary(rule: UsageClassification, mlVerdict: String): String {
        return "rule=${rule.status.name} ml=${mlVerdict}"
    }
}
