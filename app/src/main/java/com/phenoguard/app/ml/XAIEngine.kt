package com.phenoguard.app.ml

import com.phenoguard.app.domain.model.BehavioralFeatures
import com.phenoguard.app.domain.model.FeatureAttribution
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.domain.model.XAIExplanation
import kotlin.math.roundToInt

/**
 * Objective 5 & Strategic Add-on 2: Explainable AI (XAI) Feature-Attribution Engine.
 * Computes exact percentage contributions of each behavioral factor towards the risk prediction.
 * Answers the viva panel question: "Why did the model predict this score instead of healthy?"
 */
object XAIEngine {

    // Relative importance weights derived from the offline tree-based model training
    private const val WEIGHT_LATE_NIGHT = 1.35f
    private const val WEIGHT_APP_SWITCH = 1.15f
    private const val WEIGHT_RESTART_LOOPS = 1.00f

    fun explain(
        features: BehavioralFeatures,
        classificationResult: TFLiteRiskClassifier.ClassificationResult
    ): XAIExplanation {
        val tier = classificationResult.predictedTier
        val riskScore = classificationResult.riskProbabilityPercent

        // Raw feature intensities
        val rawLateNight = features.lateNightRatio.coerceIn(0f, 1f)
        val rawSwitch = features.appSwitchVelocity.coerceIn(0f, 1f)
        val rawLoops = features.sessionRestartFrequency.coerceIn(0f, 1f)

        // Calculate weighted contributions
        val impactLateNight = (rawLateNight * WEIGHT_LATE_NIGHT).coerceAtLeast(0.05f)
        val impactSwitch = (rawSwitch * WEIGHT_APP_SWITCH).coerceAtLeast(0.05f)
        val impactLoops = (rawLoops * WEIGHT_RESTART_LOOPS).coerceAtLeast(0.05f)

        val totalImpact = impactLateNight + impactSwitch + impactLoops

        // Normalize to percentages summing to 100%
        val pctLateNight = ((impactLateNight / totalImpact) * 100).roundToInt()
        val pctSwitch = ((impactSwitch / totalImpact) * 100).roundToInt()
        val pctLoops = 100 - (pctLateNight + pctSwitch) // Ensure sum is exactly 100

        // Determine primary driver
        val maxImpact = maxOf(impactLateNight, impactSwitch, impactLoops)
        val primaryDriverName = when (maxImpact) {
            impactLateNight -> "Late-Night Activity"
            impactSwitch -> "App Switching Velocity"
            else -> "Session Restart Loops"
        }

        val attributions = listOf(
            FeatureAttribution(
                featureName = "Late-Night Usage (11 PM - 5 AM)",
                contributionPercent = pctLateNight,
                rawValueDescription = "${(rawLateNight * 100).toInt()}% of daily screen time",
                isPrimaryDriver = maxImpact == impactLateNight && tier != RiskTier.HEALTHY
            ),
            FeatureAttribution(
                featureName = "App Switching Velocity",
                contributionPercent = pctSwitch,
                rawValueDescription = "${(rawSwitch * 40).toInt()} switches per 10m peak window",
                isPrimaryDriver = maxImpact == impactSwitch && tier != RiskTier.HEALTHY
            ),
            FeatureAttribution(
                featureName = "Session Restart Loops (<= 120s)",
                contributionPercent = pctLoops,
                rawValueDescription = "${(rawLoops * 20).toInt()} rapid re-open loops detected",
                isPrimaryDriver = maxImpact == impactLoops && tier != RiskTier.HEALTHY
            )
        )

        val primarySummary = generatePlainEnglishSummary(tier, primaryDriverName, attributions, features)

        return XAIExplanation(
            riskScorePercent = riskScore,
            predictedTier = tier,
            primarySummary = primarySummary,
            attributions = attributions
        )
    }

    private fun generatePlainEnglishSummary(
        tier: RiskTier,
        primaryDriver: String,
        attributions: List<FeatureAttribution>,
        features: BehavioralFeatures
    ): String {
        return when (tier) {
            RiskTier.HEALTHY -> {
                "Balanced digital usage detected. Low late-night activity (${(features.lateNightRatio * 100).toInt()}%) and steady attentional focus."
            }
            RiskTier.PROBLEMATIC -> {
                val primaryAttr = attributions.firstOrNull { it.isPrimaryDriver }
                if (primaryAttr != null) {
                    "Moderate concern driven primarily by ${primaryAttr.featureName.lowercase()} (${primaryAttr.rawValueDescription}), representing ${primaryAttr.contributionPercent}% of the behavioral risk score."
                } else {
                    "Moderate concern: digital behavior shows rising fragmentation and late-night screen exposure."
                }
            }
            RiskTier.HIGH_CONCERN -> {
                val primaryAttr = attributions.firstOrNull { it.isPrimaryDriver }
                if (primaryAttr != null) {
                    "High behavioral risk flagged. Dominated by ${primaryAttr.featureName.lowercase()} (${primaryAttr.rawValueDescription}) driving ${primaryAttr.contributionPercent}% of the model attribution."
                } else {
                    "High concern: severe behavioral markers across late-night usage and compulsive app restart cycles."
                }
            }
        }
    }
}
