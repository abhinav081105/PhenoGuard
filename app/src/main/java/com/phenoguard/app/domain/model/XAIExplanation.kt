package com.phenoguard.app.domain.model

/**
 * Feature attribution breakdown from the Explainable AI (XAI) engine.
 * Directly powers the Viva presentation XAI Visual Inspector component.
 */
data class FeatureAttribution(
    val featureName: String,
    val contributionPercent: Int, // e.g. 48%
    val rawValueDescription: String,
    val isPrimaryDriver: Boolean
)

data class XAIExplanation(
    val riskScorePercent: Int, // e.g. 78%
    val predictedTier: RiskTier,
    val primarySummary: String, // Plain-English summary
    val attributions: List<FeatureAttribution>,
    val timestamp: Long = System.currentTimeMillis()
)
