package com.phenoguard.app.data.export

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-function CSV builder for the offline export feature.
 * Produces RFC-4180-style output written locally and shared via ACTION_SEND.
 */
object UsageCsvExporter {

    private val header = listOf(
        "date",
        "timestamp_ms",
        "total_screen_time_minutes",
        "total_interaction_count",
        "late_night_ratio",
        "app_switch_velocity",
        "session_restart_frequency",
        "predicted_risk_tier",
        "risk_probability_percent",
        "primary_driver_feature",
        "baseline_flagged",
        "demo_record"
    )

    fun buildCsv(records: List<UsageRecordEntity>): String = buildString {
        appendLine(header.joinToString(","))
        records.forEach { record ->
            appendLine(
                listOf(
                    csv(record.dateString),
                    record.timestamp.toString(),
                    record.totalScreenTimeMinutes.toString(),
                    record.totalInteractionCount.toString(),
                    formatRatio(record.lateNightRatio),
                    formatRatio(record.appSwitchVelocity),
                    formatRatio(record.sessionRestartFrequency),
                    record.predictedRiskTier.toString(),
                    record.riskProbabilityPercent.toString(),
                    csv(record.primaryDriverFeature),
                    if (record.isBaselineFlagged) "1" else "0",
                    if (record.isDemoRecord) "1" else "0"
                ).joinToString(",")
            )
        }
    }

    fun buildMetadataCsv(records: List<UsageRecordEntity>): String = buildString {
        val counts: Map<Int, Int> = records.groupingBy { it.predictedRiskTier }.eachCount()
        appendLine("generated,count,total_screen_time_minutes,high_concern_records")
        val generated = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val totalMinutes = records.sumOf { it.totalScreenTimeMinutes }
        val highConcern = counts[2] ?: 0
        appendLine("$generated,$totalMinutes,$highConcern")
    }

    private fun csv(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else value

    private fun formatRatio(ratio: Float): String =
        "%.3f".format(Locale.US, ratio)
}