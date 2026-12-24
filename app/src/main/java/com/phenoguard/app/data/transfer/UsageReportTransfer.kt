package com.phenoguard.app.data.transfer

import com.phenoguard.app.data.local.entity.UsageRecordEntity
import com.phenoguard.app.domain.model.RiskTier
import com.phenoguard.app.domain.risk.AppCategory
import com.phenoguard.app.domain.risk.AppRisk
import com.phenoguard.app.domain.risk.AppRiskClassifier
import com.phenoguard.app.domain.risk.RiskLevel
import com.phenoguard.app.domain.timeline.TimelineFlag
import com.phenoguard.app.domain.timeline.TimelineSlot
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline, privacy-first cross-device report transfer.
 * Serializes/deserializes a shareable JSON snapshot of app usage and daily risk records.
 *
 * Schema 2 adds: today-only app rows with category/risk, the 15-minute timeline
 * and the parent-facing alerts. Schema 1 reports still parse (they simply have
 * no category/risk/timeline data).
 */
object UsageReportTransfer {

    private const val SCHEMA_VERSION = 3

    data class ReportApp(
        val packageName: String,
        val label: String,
        val timeMinutes: Int,
        val launchCount: Int,
        val category: String = "",
        val level: String = "",
        val reason: String = "",
        val nightMinutes: Int = 0
    )

    data class ReportDetail(
        val deviceName: String,
        val generatedAt: Long,
        val apps: List<ReportApp>,
        val records: List<UsageRecordEntity>,
        val deviceId: String = "",
        val familyCode: String? = null,
        val screenTimeMinutes: Int = 0,
        val dayStart: Long = 0L,
        val timeline: List<TimelineSlot> = emptyList(),
        val alerts: List<AppRisk> = emptyList(),
        val alertsAt: Map<String, Long> = emptyMap(),
        val status: String = "HEALTHY",
        val statusReasons: List<String> = emptyList(),
        val nightMinutes: Int = 0,
        val midnightMinutes: Int = 0,
        val riskyDays: Int = 0,
        val newApps: List<String> = emptyList(),
        val switchVelocityPer10Min: Int = 0,
        val rapidBounceRatio: Float = 0f,
        val topRiskDrivers: List<String> = emptyList(),
        val slouchScore: Float = 0f,
        val slouchPercent: Int = 0,
        val mlVerdict: String = "",
        val ruleVerdict: String = ""
    )

    fun buildReportJson(
        deviceName: String,
        apps: List<ReportApp>,
        records: List<UsageRecordEntity>,
        deviceId: String = "",
        familyCode: String? = null,
        screenTimeMinutes: Int = 0,
        dayStart: Long = 0L,
        timeline: List<TimelineSlot> = emptyList(),
        alerts: List<AppRisk> = emptyList(),
        status: String = "HEALTHY",
        statusReasons: List<String> = emptyList(),
        nightMinutes: Int = 0,
        midnightMinutes: Int = 0,
        riskyDays: Int = 0,
        newApps: List<String> = emptyList(),
        switchVelocityPer10Min: Int = 0,
        rapidBounceRatio: Float = 0f,
        topRiskDrivers: List<String> = emptyList(),
        slouchScore: Float = 0f,
        slouchPercent: Int = 0,
        mlVerdict: String = "",
        ruleVerdict: String = ""
    ): String {
        val appsJson = JSONArray()
        apps.forEach { app ->
            appsJson.put(
                JSONObject().apply {
                    put("pkg", app.packageName)
                    put("label", app.label)
                    put("minutes", app.timeMinutes)
                    put("launches", app.launchCount)
                    if (app.category.isNotEmpty()) put("cat", app.category)
                    if (app.level.isNotEmpty()) put("level", app.level)
                    if (app.reason.isNotEmpty()) put("reason", app.reason)
                    if (app.nightMinutes > 0) put("night", app.nightMinutes)
                }
            )
        }

        val recordsJson = JSONArray()
        records.forEach { rec ->
            recordsJson.put(
                JSONObject().apply {
                    put("date", rec.dateString)
                    put("timestamp", rec.timestamp)
                    put("lateNight", rec.lateNightRatio.toDouble())
                    put("switch", rec.appSwitchVelocity.toDouble())
                    put("loops", rec.sessionRestartFrequency.toDouble())
                    put("screenTime", rec.totalScreenTimeMinutes)
                    put("interactions", rec.totalInteractionCount)
                    put("risk", rec.predictedRiskTier)
                    put("prob", rec.riskProbabilityPercent)
                    put("driver", rec.primaryDriverFeature)
                    put("baseline", rec.isBaselineFlagged)
                }
            )
        }

        val timelineJson = JSONArray()
        timeline.forEach { slot ->
            timelineJson.put(
                JSONObject().apply {
                    put("t", slot.slotStart)
                    put("m", slot.activeMinutes)
                    put("d", slot.distinctPackages)
                    put("p", slot.topPackage)
                    put("label", slot.topAppLabel)
                    put("l", slot.riskLevel)
                    val flags = JSONArray()
                    slot.flags.forEach { flags.put(it.name) }
                    put("f", flags)
                }
            )
        }

        val alertsJson = JSONArray()
        alerts.forEach { alert ->
            alertsJson.put(
                JSONObject().apply {
                    put("pkg", alert.packageName)
                    put("label", alert.label)
                    put("cat", alert.category.name)
                    put("level", alert.level.name)
                    put("reason", alert.reason)
                    put("minutes", alert.minutes)
                    put("at", System.currentTimeMillis())
                    put("launches", alert.launches)
                    put("night", alert.nightMinutes)
                    put("mid", alert.midnightMinutes)
                }
            )
        }

        return JSONObject().apply {
            put("schema", SCHEMA_VERSION)
            put("deviceName", deviceName)
            put("generatedAt", System.currentTimeMillis())
            put("deviceId", deviceId)
            if (familyCode != null) put("familyCode", familyCode)
            put("screenTime", screenTimeMinutes)
            if (dayStart > 0) put("dayStart", dayStart)
            put("status", status)
            val reasonsJson = JSONArray()
            statusReasons.forEach { reasonsJson.put(it) }
            put("statusReasons", reasonsJson)
            put("night", nightMinutes)
            put("midnight", midnightMinutes)
            put("riskyDays", riskyDays)
            put("switchVelocityPer10Min", switchVelocityPer10Min)
            put("rapidBounceRatio", rapidBounceRatio.toDouble())
            put("slouchScore", slouchScore.toDouble())
            put("slouchPercent", slouchPercent)
            if (mlVerdict.isNotBlank()) put("mlVerdict", mlVerdict)
            if (ruleVerdict.isNotBlank()) put("ruleVerdict", ruleVerdict)
            val driversJson = JSONArray()
            topRiskDrivers.forEach { driversJson.put(it) }
            put("topRiskDrivers", driversJson)
            val newAppsJson = JSONArray()
            newApps.forEach { newAppsJson.put(it) }
            put("newApps", newAppsJson)
            put("apps", appsJson)
            put("records", recordsJson)
            put("timeline", timelineJson)
            put("alerts", alertsJson)
        }.toString()
    }

    fun isReportJson(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.startsWith("{") && trimmed.contains("\"schema\"")
    }

    fun parseReportJson(json: String): ReportDetail? {
        return try {
            val root = JSONObject(json)
            val schema = root.optInt("schema", 0)
            if (schema !in 1..SCHEMA_VERSION) return null

            val apps = (root.optJSONArray("apps") ?: JSONArray()).let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val pkg = item.optString("pkg")
                        val label = item.optString("label", pkg)
                        val minutes = item.optInt("minutes")
                        val night = item.optInt("night", 0)
                        val level = item.optString("level", "")
                        val category = item.optString("cat", "")
                        add(
                            ReportApp(
                                packageName = pkg,
                                label = label,
                                timeMinutes = minutes,
                                launchCount = item.optInt("launches"),
                                category = category,
                                level = level,
                                reason = item.optString("reason", ""),
                                nightMinutes = night
                            )
                        )
                    }
                }
            }

            val records = (root.optJSONArray("records") ?: JSONArray()).let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        add(
                            UsageRecordEntity(
                                dateString = item.optString("date"),
                                timestamp = item.optLong("timestamp", 0L),
                                lateNightRatio = item.optDouble("lateNight", 0.0).toFloat(),
                                appSwitchVelocity = item.optDouble("switch", 0.0).toFloat(),
                                sessionRestartFrequency = item.optDouble("loops", 0.0).toFloat(),
                                totalScreenTimeMinutes = item.optInt("screenTime"),
                                totalInteractionCount = item.optInt("interactions"),
                                predictedRiskTier = item.optInt("risk"),
                                riskProbabilityPercent = item.optInt("prob"),
                                primaryDriverFeature = item.optString("driver", "Balanced"),
                                isBaselineFlagged = item.optBoolean("baseline"),
                                isDemoRecord = true
                            )
                        )
                    }
                }
            }

            val timeline = (root.optJSONArray("timeline") ?: JSONArray()).let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val flagsArr = item.optJSONArray("f") ?: JSONArray()
                        val flags = buildList {
                            for (j in 0 until flagsArr.length()) {
                                val name = flagsArr.optString(j, "")
                                TimelineFlag.entries.firstOrNull { it.name == name }?.let { add(it) }
                            }
                        }
                        add(
                            TimelineSlot(
                                slotStart = item.optLong("t", 0L),
                                activeMinutes = item.optInt("m", 0),
                                distinctPackages = item.optInt("d", 0),
                                flags = flags,
                                topPackage = item.optString("p", ""),
                                topAppLabel = item.optString("label", ""),
                                riskLevel = item.optInt("l", 0)
                            )
                        )
                    }
                }.filter { it.slotStart > 0 }
            }

            val alertsAt = mutableMapOf<String, Long>()
            val alerts = (root.optJSONArray("alerts") ?: JSONArray()).let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        val pkg = item.optString("pkg")
                        val label = item.optString("label", pkg)
                        val levelName = item.optString("level", "HIGH")
                        val level = RiskLevel.entries.firstOrNull { it.name == levelName }
                            ?: RiskLevel.HIGH
                        val category = AppCategory.entries
                            .firstOrNull { it.name == item.optString("cat", "") }
                            ?: AppRiskClassifier.categoryOf(pkg, label)
                        add(
                            AppRisk(
                                packageName = pkg,
                                label = label,
                                minutes = item.optInt("minutes", 0),
                                nightMinutes = 0,
                                category = category,
                                level = level,
                                reason = item.optString("reason", ""),
                                launches = item.optInt("launches", 0),
                                midnightMinutes = item.optInt("mid", 0)
                            ).also { alertsAt[pkg] = item.optLong("at", 0L) }
                        )
                    }
                }
            }

            ReportDetail(
                deviceName = root.optString("deviceName", "Unknown device"),
                generatedAt = root.optLong("generatedAt", System.currentTimeMillis()),
                apps = apps,
                records = records,
                deviceId = root.optString("deviceId", ""),
                familyCode = if (root.has("familyCode")) root.optString("familyCode") else null,
                screenTimeMinutes = root.optInt("screenTime", 0),
                dayStart = root.optLong("dayStart", 0L),
                timeline = timeline,
                alerts = alerts,
                alertsAt = alertsAt,
                status = root.optString("status", "HEALTHY"),
                statusReasons = buildList {
                    val arr = root.optJSONArray("statusReasons") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "")
                        if (s.isNotBlank()) add(s)
                    }
                },
                nightMinutes = root.optInt("night", 0),
                midnightMinutes = root.optInt("midnight", 0),
                riskyDays = root.optInt("riskyDays", 0),
                newApps = buildList {
                    val arr = root.optJSONArray("newApps") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "")
                        if (s.isNotBlank()) add(s)
                    }
                },
                switchVelocityPer10Min = root.optInt("switchVelocityPer10Min", 0),
                rapidBounceRatio = root.optDouble("rapidBounceRatio", 0.0).toFloat().coerceIn(0f, 1f),
                topRiskDrivers = buildList {
                    val arr = root.optJSONArray("topRiskDrivers") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "")
                        if (s.isNotBlank()) add(s)
                    }
                },
                slouchScore = root.optDouble("slouchScore", 0.0).toFloat().coerceIn(0f, 1f),
                slouchPercent = root.optInt("slouchPercent", 0).coerceIn(0, 100),
                mlVerdict = root.optString("mlVerdict", ""),
                ruleVerdict = root.optString("ruleVerdict", "")
            )
        } catch (e: Exception) {
            null
        }
    }

    fun summarize(detail: ReportDetail): String {
        val tier = detail.records.maxByOrNull { it.riskProbabilityPercent }?.getRiskTier()
            ?: RiskTier.HEALTHY
        val total = detail.apps.sumOf { it.timeMinutes }
        val topApp = detail.apps.maxByOrNull { it.timeMinutes }
        val top = topApp?.let { "${it.label} (${it.timeMinutes}m)" } ?: "no apps reported"
        return "${detail.deviceName}: $total min across ${detail.apps.size} apps | top: $top | peak risk ${tier.displayName}"
    }
}




