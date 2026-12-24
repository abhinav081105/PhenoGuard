package com.phenoguard.app.ml

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Local explainability via leave-one-out perturbation against a healthy baseline.
 *
 * For each feature, we replace the current value with a "healthy baseline" value,
 * re-run inference, and measure how much the risky probability (RISKY + NEEDS_ACTION)
 * drops. Bigger drop => stronger risk driver.
 */
object RiskExplainer {

    data class Driver(
        val featureIndex: Int,
        val featureName: String,
        val label: String,
        val contributionPercent: Int,
        val deltaRiskProbability: Float
    )

    private val LABELS = mapOf(
        "total_mins" to "High screen time",
        "night_ratio" to "Late-night usage",
        "midnight_mins" to "After-midnight usage",
        "heavy_app_ratio" to "Heavy app usage",
        "switch_velocity_10m" to "Rapid app switching",
        "rapid_bounce_ratio" to "Rapid app hopping",
        "slouch_score" to "Close/slouched posture",
        "risky_streak" to "Repeated risky days"
    )

    fun explainTopDrivers(
        rawFeatures: FloatArray,
        classifier: MlRiskClassifier,
        topK: Int = 3
    ): List<Driver> {
        val names = classifier.featureNames()
        val baseline = classifier.healthyBaselineRaw()
        val current = classifier.normalize(rawFeatures.copyOf())
        val baseRisk = riskProb(classifier.classifyNormalized(current))

        val drivers = ArrayList<Driver>()
        for (i in rawFeatures.indices) {
            val baselineValue = baseline.getOrElse(i) { rawFeatures[i] }
            // Only explain features that are worse/equal to baseline in risk direction.
            val perturbedRaw = rawFeatures.copyOf()
            perturbedRaw[i] = baselineValue
            val perturbedNorm = classifier.normalize(perturbedRaw)
            val perturbedRisk = riskProb(classifier.classifyNormalized(perturbedNorm))
            val delta = (baseRisk - perturbedRisk).coerceAtLeast(0f)
            val name = names.getOrElse(i) { "feature_$i" }
            drivers += Driver(
                featureIndex = i,
                featureName = name,
                label = LABELS[name] ?: humanize(name),
                contributionPercent = 0,
                deltaRiskProbability = delta
            )
        }

        val total = drivers.sumOf { it.deltaRiskProbability.toDouble() }.toFloat()
        val normalized = if (total <= 0.0001f) {
            // fallback: use raw magnitude relative to baseline
            val mags = drivers.map {
                val base = baseline.getOrElse(it.featureIndex) { 0f }
                val cur = rawFeatures.getOrElse(it.featureIndex) { 0f }
                abs(cur - base)
            }
            val magTotal = mags.sum().takeIf { it > 0.0001f } ?: 1f
            drivers.mapIndexed { idx, d -> d.copy(contributionPercent = ((mags[idx] / magTotal) * 100f).roundToInt()) }
        } else {
            drivers.map { d -> d.copy(contributionPercent = ((d.deltaRiskProbability / total) * 100f).roundToInt()) }
        }

        return normalized
            .sortedWith(compareByDescending<Driver> { it.contributionPercent }.thenByDescending { it.deltaRiskProbability })
            .take(topK)
            .map { it.copy(contributionPercent = it.contributionPercent.coerceIn(0, 100)) }
    }

    fun formatDrivers(drivers: List<Driver>): List<String> =
        drivers.filter { it.contributionPercent > 0 }
            .take(3)
            .map { "${it.label} (+${it.contributionPercent}%)" }

    fun formatDriversAsJson(drivers: List<Driver>): String {
        // small JSON array of objects, no external dependency
        val items = drivers.take(3).joinToString(",") { d ->
            """{"name":"${escape(d.featureName)}","label":"${escape(d.label)}","pct":${d.contributionPercent}}"""
        }
        return "[$items]"
    }

    fun parseDriverLabels(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        val raw = json.trim()
        if (!raw.startsWith("[")) return emptyList()
        // lightweight parse for our own format
        val labelRegex = Regex("\"label\"\\s*:\\s*\"([^\"]+)\"")
        val pctRegex = Regex("\"pct\"\\s*:\\s*(\\d+)")
        val labels = labelRegex.findAll(raw).map { it.groupValues[1] }.toList()
        val pcts = pctRegex.findAll(raw).map { it.groupValues[1].toIntOrNull() ?: 0 }.toList()
        return labels.mapIndexed { i, label -> "$label (+${pcts.getOrElse(i) { 0 }}%)" }
            .filter { !it.contains("(+0%)") }
    }

    private fun riskProb(probs: FloatArray): Float =
        (probs.getOrElse(2) { 0f } + probs.getOrElse(3) { 0f }).coerceIn(0f, 1f)

    private fun humanize(name: String): String =
        name.replace('_', ' ').replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString()
        }

    private fun escape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}

