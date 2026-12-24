package com.phenoguard.app.remote.cloud

import android.content.Context
import com.phenoguard.app.domain.risk.AppCategory
import com.phenoguard.app.domain.risk.AppRisk
import com.phenoguard.app.domain.risk.AppRiskClassifier
import com.phenoguard.app.domain.risk.RiskLevel
import org.json.JSONArray
import org.json.JSONObject

/**
 * The parent's last-known view of the child, cached on disk so the dashboard
 * is never blank while Firebase reconnects.
 */
object ChildSnapshotStore {

    private const val PREFS = "phenoguard_child_snapshot"
    private const val KEY_STATE = "state_json"
    private const val KEY_REPORT = "report_json"
    private const val KEY_ALERT_PREFIX = "alert_at_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveState(context: Context, json: String) {
        prefs(context).edit().putString(KEY_STATE, json).apply()
    }

    fun state(context: Context): String? = prefs(context).getString(KEY_STATE, null)

    fun saveReport(context: Context, json: String) {
        prefs(context).edit().putString(KEY_REPORT, json).apply()
    }

    fun report(context: Context): String? = prefs(context).getString(KEY_REPORT, null)

    /** Cooldown so one long session does not post an alert every 15 seconds. */
    fun lastAlertAt(context: Context, key: String): Long =
        prefs(context).getLong(KEY_ALERT_PREFIX + key, 0L)

    fun markAlert(context: Context, key: String, at: Long = System.currentTimeMillis()) {
        prefs(context).edit().putLong(KEY_ALERT_PREFIX + key, at).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }

    /** Midnight rollover: alert cooldowns start fresh on each new day. */
    fun clearDailyCooldowns(context: Context) {
        val p = prefs(context)
        val editor = p.edit()
        p.all.keys.filter { it.startsWith(KEY_ALERT_PREFIX) }.forEach { editor.remove(it) }
        editor.apply()
    }

    /**
     * Drops the cached child snapshot/report at rollover. Keeping them would
     * render yesterday's usage under today's date until the next heartbeat.
     */
    fun clearForNewDay(context: Context) {
        prefs(context).edit()
            .remove(KEY_STATE)
            .remove(KEY_REPORT)
            .apply()
    }
}

/** Parsed child state (the 15-second heartbeat). */
data class ChildStateSnapshot(
    val childId: String = "",
    val name: String = "Child device",
    val usedMinutes: Int = 0,
    val limitMinutes: Int = 0,
    val sessionActive: Boolean = false,
    val sessionLeft: Int = 0,
    val hasUsage: Boolean = false,
    val currentApp: String = "",
    val riskPercent: Int = 0,
    val apps: List<AppRisk> = emptyList(),
    val alerts: List<AppRisk> = emptyList(),
    val locationSharing: Boolean = false,
    val updatedAt: Long = 0L,
    val status: String = "HEALTHY",
    val statusReasons: List<String> = emptyList(),
    val nightMinutes: Int = 0,
    val midnightMinutes: Int = 0,
    val riskyDays: Int = 0,
    val newApps: List<String> = emptyList(),
    val restrictedCount: Int = 0,
    /** Child's local midnight for the data in this heartbeat. */
    val dayStart: Long = 0L,
    val switchVelocityPer10Min: Int = 0,
    val rapidBounceRatio: Float = 0f,
    val topRiskDrivers: List<String> = emptyList(),
    val slouchScore: Float = 0f,
    val slouchPercent: Int = 0,
    val mlVerdict: String = "",
    val ruleVerdict: String = ""
) {
    val online: Boolean
        get() = updatedAt > 0 && System.currentTimeMillis() - updatedAt < 90_000L
}

object ChildFeed {

    fun parseState(raw: String): ChildStateSnapshot? = runCatching {
        val json = JSONObject(raw)
        val apps = parseRiskArray(json.optJSONArray("apps"))
            .sortedByDescending { it.minutes }
        val alerts = parseRiskArray(json.optJSONArray("alerts"))
            .sortedWith(compareByDescending<AppRisk> { it.level.rank }.thenByDescending { it.minutes })
        ChildStateSnapshot(
            childId = json.optString("childId", ""),
            name = json.optString("name", "Child device"),
            usedMinutes = json.optInt("used", 0),
            limitMinutes = json.optInt("limit", 0),
            sessionActive = json.optBoolean("sessionActive", false),
            sessionLeft = json.optInt("sessionLeft", 0),
            hasUsage = json.optBoolean("hasUsage", false),
            currentApp = json.optString("currentApp", ""),
            riskPercent = json.optInt("risk", 0),
            apps = apps,
            alerts = alerts,
            locationSharing = json.optBoolean("locationSharing", false),
            updatedAt = json.optLong("ts", 0L),
            status = json.optString("status", "HEALTHY"),
            statusReasons = parseStrings(json.optJSONArray("statusReasons")),
            nightMinutes = json.optInt("night", 0),
            midnightMinutes = json.optInt("midnight", 0),
            riskyDays = json.optInt("riskyDays", 0),
            newApps = parseStrings(json.optJSONArray("newApps")),
            restrictedCount = json.optInt("restrictedCount", 0),
            dayStart = json.optLong("dayStart", 0L),
            switchVelocityPer10Min = json.optInt("switchVelocityPer10Min", 0),
            rapidBounceRatio = json.optDouble("rapidBounceRatio", 0.0).toFloat().coerceIn(0f, 1f),
            topRiskDrivers = parseStrings(json.optJSONArray("topRiskDrivers")),
            slouchScore = json.optDouble("slouchScore", 0.0).toFloat().coerceIn(0f, 1f),
            slouchPercent = json.optInt("slouchPercent", 0).coerceIn(0, 100),
            mlVerdict = json.optString("mlVerdict", ""),
            ruleVerdict = json.optString("ruleVerdict", "")
        )
    }.getOrNull()

    private fun parseStrings(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optString(i, "")
                if (value.isNotBlank()) add(value)
            }
        }
    }

    private fun parseRiskArray(array: JSONArray?): List<AppRisk> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val pkg = item.optString("pkg")
                if (pkg.isEmpty()) continue
                val label = item.optString("label", pkg)
                val minutes = item.optInt("minutes", 0)
                val level = RiskLevel.entries
                    .firstOrNull { it.name == item.optString("level", "") }
                val category = AppCategory.entries
                    .firstOrNull { it.name == item.optString("cat", "") }
                val fallback = AppRiskClassifier.assess(
                    packageName = pkg,
                    label = label,
                    minutes = minutes,
                    nightMinutes = item.optInt("night", 0)
                )
                add(
                    fallback.copy(
                        category = category ?: fallback.category,
                        level = level ?: fallback.level,
                        reason = item.optString("reason", fallback.reason),
                        launches = item.optInt("launches", fallback.launches),
                        midnightMinutes = item.optInt("mid", fallback.midnightMinutes)
                    )
                )
            }
        }
    }
}


