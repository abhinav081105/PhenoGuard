package com.phenoguard.app.domain.predictive

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class TrendTier(val displayName: String) {
    IMPROVING("Improving"),
    STABLE("Stable"),
    RISING("Rising risk")
}

data class ForecastResult(
    val trendTier: TrendTier,
    val riskSlopePerDay: Float,
    val predictedTomorrowRisk: Int,
    val daysUntilHighConcern: Int?,
    val drivers: List<String>
)

/**
 * Predicts near-term behavioural risk from the daily record history.
 * Non-clinical: a trend estimate from digital behaviour, not a diagnosis.
 */
object WellbeingForecaster {

    private const val HIGH_CONCERN_THRESHOLD = 75
    private const val SLOPE_SENSITIVITY = 0.8f

    fun forecast(records: List<UsageRecordEntity>): ForecastResult? {
        val points = records.sortedBy { it.timestamp }
        if (points.size < 3) return null

        val x = points.indices.map { it.toFloat() }
        val lastRisk = points.last().riskProbabilityPercent.toFloat()

        val riskSlope = leastSquaresSlope(x, points.map { it.riskProbabilityPercent.toFloat() })
        val trendTier = when {
            riskSlope < -SLOPE_SENSITIVITY -> TrendTier.IMPROVING
            riskSlope > SLOPE_SENSITIVITY -> TrendTier.RISING
            else -> TrendTier.STABLE
        }

        val predictedTomorrow = (lastRisk + riskSlope).roundToInt().coerceIn(0, 100)

        val daysUntilHigh = when {
            lastRisk >= HIGH_CONCERN_THRESHOLD -> 0
            riskSlope <= 0.01f -> null
            else -> ceil((HIGH_CONCERN_THRESHOLD - lastRisk) / riskSlope).toInt().coerceAtMost(14)
        }

        val driverSlopes = listOf(
            "late-night activity" to leastSquaresSlope(x, points.map { it.lateNightRatio * 100f }),
            "app switching" to leastSquaresSlope(x, points.map { it.appSwitchVelocity * 100f }),
            "session loops" to leastSquaresSlope(x, points.map { it.sessionRestartFrequency * 100f }),
            "screen time" to leastSquaresSlope(x, points.map { it.totalScreenTimeMinutes.toFloat() })
        )
        val drivers = driverSlopes
            .filter { it.second > 0.5f }
            .sortedByDescending { it.second }
            .take(2)
            .map { it.first }

        return ForecastResult(
            trendTier = trendTier,
            riskSlopePerDay = riskSlope,
            predictedTomorrowRisk = predictedTomorrow,
            daysUntilHighConcern = daysUntilHigh,
            drivers = drivers
        )
    }

    fun summary(forecast: ForecastResult): String {
        val head = when (forecast.trendTier) {
            TrendTier.RISING -> "Your risk trend is rising (+${"%.1f".format(forecast.riskSlopePerDay)}/day)."
            TrendTier.IMPROVING -> "Your risk trend is improving."
            TrendTier.STABLE -> "Your risk trend is stable."
        }
        val forecastLine = when (forecast.daysUntilHighConcern) {
            0 -> "Risk is already in the high-concern band."
            null -> "No near-term high-concern projection."
            else -> "Predicted to reach high concern in ~${forecast.daysUntilHighConcern} days."
        }
        val driverLine = if (forecast.drivers.isEmpty()) {
            ""
        } else {
            " Rising drivers: ${forecast.drivers.joinToString(", ")}."
        }
        return "$head $forecastLine$driverLine"
    }

    private fun leastSquaresSlope(x: List<Float>, y: List<Float>): Float {
        val n = x.size
        if (n < 2) return 0f
        var sumX = 0f
        var sumY = 0f
        var sumXY = 0f
        var sumXX = 0f
        for (i in 0 until n) {
            sumX += x[i]
            sumY += y[i]
            sumXY += x[i] * y[i]
            sumXX += x[i] * x[i]
        }
        val denominator = (n * sumXX - sumX * sumX)
        if (denominator == 0f) return 0f
        return (n * sumXY - sumX * sumY) / denominator
    }
}