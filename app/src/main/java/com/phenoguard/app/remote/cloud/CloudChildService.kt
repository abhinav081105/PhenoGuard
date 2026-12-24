package com.phenoguard.app.remote.cloud

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.data.collector.UsageStatsHelper
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.settings.FamilySettings
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.LocationSharing
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.classify.RiskHistory
import com.phenoguard.app.domain.classify.UsageClassification
import com.phenoguard.app.domain.classify.UsageClassifier
import com.phenoguard.app.domain.classify.UsageStatus
import com.phenoguard.app.domain.risk.AppRisk
import com.phenoguard.app.domain.risk.AppRiskClassifier
import com.phenoguard.app.domain.risk.RiskLevel
import com.phenoguard.app.domain.timeline.UsageTimelineAnalyzer
import com.phenoguard.app.ml.MlFeatureBuilder
import com.phenoguard.app.ml.MlRiskClassifier
import com.phenoguard.app.ml.RiskExplainer
import com.phenoguard.app.remote.location.ChildLocationProvider
import com.phenoguard.app.service.ChildModeService
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Child-side uplink.
 *
 * Publishes, to the paired family's Realtime Database node:
 *  - a live state every 15 s (usage, limit, session, current app, top apps),
 *  - a full report every 5 minutes (apps + daily records),
 *  - a location fix every minute while the child has sharing switched on,
 *  - and listens for parent commands (lock / limit / session).
 */
class CloudChildService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private var lastCriticalSignature: String = ""
    private var lastRestrictedPackage: String? = null
    private var lastClassification: UsageClassification? = null
    private var lastStatusKey: String = ""
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground()
        listen()
        pushLoop()
        reportLoop()
        restrictedLoop()
        newAppScanLoop()
        registerConnectivity()
        locationLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        networkCallback?.let { cb ->
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        scope.cancel()
        super.onDestroy()
    }

    /** Replays buffered state/report/alert payloads when the phone comes back online. */
    private fun registerConnectivity() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch { CloudFamily.flushOutbox(this@CloudChildService) }
            }
        }
        runCatching {
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    private fun startForeground() {
        val channelId = "cloud_child"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Family control", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val sharing = LocationSharing.enabled(this) && hasLocationPermission()
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("PhenoGuard")
            .setContentText(
                if (sharing) "Sharing screen time and location with your parent"
                else "Sharing screen time with your parent"
            )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            if (sharing) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(201, notif, type)
        } else {
            startForeground(201, notif)
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun listen() {
        scope.launch {
            CloudFamily.listenCommands(this@CloudChildService).collect { raw ->
                try {
                    val obj = JSONObject(raw)
                    val cmd = obj.getString("cmd")
                    val p = JSONObject(obj.optString("p"))
                    when (cmd) {
                        "LOCK_NOW" -> DeviceAdminHelper.lockNow(this@CloudChildService)
                        "SET_DAILY_LIMIT" -> {
                            val m = p.optInt("minutes", -1)
                            if (m > 0) WellbeingSettings.setDailyGoalMinutes(this@CloudChildService, m)
                        }
                        "START_SESSION" -> {
                            val m = p.optInt("minutes", 30)
                            GuardianSettings.startChildMode(this@CloudChildService, m)
                            ChildModeService.start(this@CloudChildService)
                        }
                        "END_SESSION" -> {
                            GuardianSettings.endChildMode(this@CloudChildService)
                            ChildModeService.stop(this@CloudChildService)
                        }
                        "SET_RESTRICTED_APPS" -> {
                            val arr = p.optJSONArray("packages")
                                ?: org.json.JSONArray(p.optString("packages", "[]"))
                            val packages = buildSet {
                                for (i in 0 until arr.length()) {
                                    arr.optString(i, "").takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                            }
                            RestrictedApps.replace(this@CloudChildService, packages)
                            lastRestrictedPackage = null
                            pushState()
                        }
                        "SET_BEDTIME" -> {
                            WellbeingSettings.setBedtimeEnabled(
                                this@CloudChildService, p.optBoolean("enabled", true)
                            )
                            if (p.has("start")) {
                                WellbeingSettings.setBedtimeStartMinutes(
                                    this@CloudChildService, p.optInt("start")
                                )
                            }
                            if (p.has("end")) {
                                WellbeingSettings.setBedtimeEndMinutes(
                                    this@CloudChildService, p.optInt("end")
                                )
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun pushLoop() {
        scope.launch {
            while (isActive) {
                pushState()
                delay(15_000)
            }
        }
    }

    private fun pushState() {
        scope.launch { pushStateNow() }
    }

    private suspend fun pushStateNow() {
        val app = this@CloudChildService
        val snap = PairingManager.get(app).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return

        val stats = UsageStatsHelper(app)
        val has = runCatching { stats.hasUsageStatsPermission() }.getOrDefault(false)
        val start = stats.startOfToday()
        val now = System.currentTimeMillis()

        val snapshot = if (has) {
            runCatching { stats.usageSnapshot(start, now, appLimit = 8) }.getOrNull()
        } else null
        val used = ((snapshot?.screenTimeMillis ?: 0L) / 60_000L).toInt()
        val switchVelocityPer10Min = snapshot?.switchVelocityPer10Min ?: 0
        val rapidBounceRatio = snapshot?.rapidBounceRatio ?: 0f
        val restricted = RestrictedApps.all(app)
        val risks = risksOf(stats, snapshot?.apps ?: emptyList(), restricted)
        val alerts = AppRiskClassifier.alerts(risks)

        // Four-level verdict (module 2) from duration + category + time slot +
        // launch frequency + restricted list + previous days.
        val nightMinutes = risks.sumOf { it.nightMinutes }
        val midnightMinutes = risks.sumOf { it.midnightMinutes }
        val launches = (snapshot?.apps ?: emptyList()).associate { it.packageName to it.launchCount }
        val previousRiskyDays = runCatching { RiskHistory.riskyStreakDays(app) }.getOrDefault(0)
        val ruleClassification = UsageClassifier.classify(
            totalMinutes = used,
            nightMinutes = nightMinutes,
            risks = risks,
            restrictedPackages = restricted,
            riskyDays = previousRiskyDays,
            midnightMinutes = midnightMinutes,
            launchCounts = launches
        )

        val slouchScore = runCatching {
            val dao = AppDatabase.getInstance(app).postureDao()
            dao.averageSlouch(start, now) ?: 0f
        }.getOrDefault(0f).coerceIn(0f, 1f)
        val slouchCount = runCatching { AppDatabase.getInstance(app).postureDao().countAll(start, now) }.getOrDefault(0)
        val slouchedCount = runCatching { AppDatabase.getInstance(app).postureDao().countSlouched(start, now, 0.6f) }.getOrDefault(0)
        val slouchPercent = if (slouchCount > 0) ((slouchedCount * 100f) / slouchCount).toInt().coerceIn(0, 100) else 0

        val ml = runCatching {
            val classifier = MlRiskClassifier(app)
            val features = MlFeatureBuilder.build(
                totalMinutes = used,
                risks = risks,
                snapshot = snapshot,
                riskyStreak = previousRiskyDays,
                slouchScore = slouchScore
            )
            val result = classifier.classify(features)
            val drivers = RiskExplainer.explainTopDrivers(features, classifier, topK = 3)
            classifier.close()
            Triple(result, drivers, features)
        }.getOrNull()

        val mlVerdict = ml?.first?.verdict ?: ruleClassification.status.name
        val mlConfidence = ml?.first?.confidencePercent ?: 0
        val topRiskDrivers = ml?.second?.let { RiskExplainer.formatDrivers(it) } ?: emptyList()

        val classification = if (ml != null) {
            val mlStatus = UsageStatus.fromName(mlVerdict)
            ruleClassification.copy(
                status = mlStatus,
                reasons = (topRiskDrivers.take(2) + ruleClassification.reasons).distinct().take(4)
            )
        } else {
            ruleClassification
        }

        RiskHistory.recordToday(app, classification.status)
        val riskyDays = runCatching { RiskHistory.riskyStreakDays(app) }.getOrDefault(previousRiskyDays)
        lastClassification = classification
        publishVerdictIfNeeded(classification, risks)

        if (RiskHistory.shouldEscalateWeekly(app, riskyDays)) {
            ChildAlertReporter.publish(
                context = app,
                type = "WEEKLY_ESCALATION",
                severity = "urgent",
                title = "Weekly escalation: $riskyDays risky days",
                detail = "${classification.summary}. Please review the weekly pattern."
            )
        }

        val limit = WellbeingSettings.dailyGoalMinutes(app)
        val sessionActive = GuardianSettings.childModeActive(app)
        val left = if (sessionActive) (GuardianSettings.childRemainingMillis(app) / 60_000L).toInt() else 0

        val currentPkg = if (has) runCatching { stats.currentForegroundPackage() }.getOrNull() else null

        val appsJson = JSONArray()
        risks.forEach { appsJson.put(riskJson(it)) }
        val alertsJson = JSONArray()
        alerts.forEach { alertsJson.put(riskJson(it)) }

        val risk = runCatching {
            AppDatabase.getInstance(app).usageMetricsDao().getLatestRecord()?.riskProbabilityPercent
        }.getOrNull() ?: 0

        val obj = JSONObject()
            .put("childId", CloudFamily.childId(app))
            .put("name", android.os.Build.MODEL)
            .put("used", used)
            .put("limit", limit)
            .put("sessionActive", sessionActive)
            .put("sessionLeft", left)
            .put("hasUsage", has)
            .put("currentApp", if (currentPkg != null) stats.appLabel(currentPkg) else "")
            .put("currentPkg", currentPkg ?: "")
            .put("risk", risk)
            .put("dayStart", start)
            .put("apps", appsJson)
            .put("alerts", alertsJson)
            .put("status", classification.status.name)
            .put("statusReasons", JSONArray(classification.reasons))
            .put("night", nightMinutes)
            .put("midnight", midnightMinutes)
            .put("riskyDays", riskyDays)
            .put("switchVelocityPer10Min", switchVelocityPer10Min)
            .put("rapidBounceRatio", rapidBounceRatio.toDouble())
            .put("topRiskDrivers", JSONArray(topRiskDrivers))
            .put("slouchScore", slouchScore.toDouble())
            .put("slouchPercent", slouchPercent)
            .put("mlVerdict", mlVerdict)
            .put("ruleVerdict", ruleClassification.status.name)
            .put("mlConfidence", mlConfidence)
            .put("newApps", JSONArray(RestrictedApps.newApps(app).map { it.label }))
            .put("restrictedCount", restricted.size)
            .put("locationSharing", LocationSharing.enabled(app) && hasLocationPermission())
            .put("ts", System.currentTimeMillis())
        CloudFamily.publishChildState(app, obj.toString())

        // A newly critical app must reach the parent within one heartbeat, not
        // on the five-minute report cadence.
        val criticalSignature = alerts
            .filter { it.level.rank >= RiskLevel.CRITICAL.rank }
            .joinToString("|") { it.packageName }
        val verdictSignature = "${classification.status.name}|$criticalSignature"
        if (verdictSignature != lastCriticalSignature) {
            lastCriticalSignature = verdictSignature
            if (criticalSignature.isNotEmpty() ||
                classification.status.rank >= UsageStatus.RISKY.rank
            ) pushReport()
        }
    }

    /** Warning for Risky, urgent high-priority alert for Needs Action (modules 3.1/3.2). */
    private fun publishVerdictIfNeeded(classification: UsageClassification, risks: List<AppRisk>) {
        if (classification.status.rank < UsageStatus.RISKY.rank) {
            lastStatusKey = ""
            return
        }
        val top = risks.maxByOrNull { it.minutes }
        val key = classification.status.name + "|" + classification.reasons.firstOrNull()
        if (key == lastStatusKey) return
        lastStatusKey = key
        val urgent = classification.status == UsageStatus.NEEDS_ACTION
        ChildAlertReporter.publish(
            context = this,
            type = "USAGE_${classification.status.name}",
            severity = if (urgent) "urgent" else "warning",
            title = "${classification.status.label}: ${top?.label ?: "screen time"}",
            detail = classification.summary.ifEmpty { "Usage reached ${classification.status.label}." }
                .plus(". Daily limit ${WellbeingSettings.dailyGoalMinutes(this)} min."),
            packageName = top?.packageName ?: "",
            label = top?.label ?: "",
            durationMinutes = classification.totalMinutes
        )
    }

    private fun risksOf(
        stats: UsageStatsHelper,
        apps: List<UsageStatsHelper.AppUsageAggregate>,
        restricted: Set<String> = RestrictedApps.all(this)
    ): List<AppRisk> = apps.map { agg ->
        AppRiskClassifier.assess(
            packageName = agg.packageName,
            label = stats.appLabel(agg.packageName),
            minutes = (agg.totalTimeForegroundMillis / 60_000L).toInt(),
            nightMinutes = (agg.nightMillis / 60_000L).toInt(),
            launches = agg.launchCount,
            restrictedPackages = restricted,
            midnightMinutes = (agg.midnightMillis / 60_000L).toInt()
        )
    }

    /**
     * Restricted-app launches are checked every 1.5 s (on foreground transitions
     * from UsageStatsManager) so the parent alert is effectively instant rather
     * than waiting for the 15-second usage heartbeat.
     */
    private fun restrictedLoop() {
        scope.launch {
            while (isActive) {
                runCatching {
                    val restricted = RestrictedApps.all(this@CloudChildService)
                    val stats = UsageStatsHelper(this@CloudChildService)
                    val pkg = if (restricted.isNotEmpty()) {
                        stats.currentForegroundPackage(lookBackMillis = 12_000L)
                    } else null
                    when {
                        pkg == null || pkg !in restricted -> lastRestrictedPackage = null

                        pkg != lastRestrictedPackage -> {
                            lastRestrictedPackage = pkg
                            if (!RestrictedApps.recentlyAlerted(this@CloudChildService, pkg)) {
                                RestrictedApps.markAlerted(this@CloudChildService, pkg)
                                val label = stats.appLabel(pkg)
                                ChildAlertReporter.publish(
                                    context = this@CloudChildService,
                                    type = "RESTRICTED_APP",
                                    severity = "urgent",
                                    title = "Restricted app opened: $label",
                                    detail = "This app is on the parent's restricted list.",
                                    packageName = pkg,
                                    label = label
                                )
                            }
                        }
                    }
                }
                delay(1_500)
            }
        }
    }

    /**
     * Module 1.5: new-install detection that does not depend on the protected
     * PACKAGE_ADDED broadcast reaching a manifest receiver (some OEM/emulator
     * install paths skip it). A periodic scan of user-installed apps is compared
     * with the last known set; the first scan only seeds the baseline.
     */
    private fun newAppScanLoop() {
        scope.launch {
            delay(10_000)
            while (isActive) {
                runCatching {
                    val pm = this@CloudChildService.packageManager
                    val installed = pm.getInstalledApplications(0)
                        .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                        .map { it.packageName }
                        .toSet()
                    val newPackages = RestrictedApps.detectNewInstalls(this@CloudChildService, installed)
                    newPackages.forEach { pkg ->
                        val label = runCatching {
                            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                        }.getOrDefault(pkg.substringAfterLast('.'))
                        RestrictedApps.recordNewApp(this@CloudChildService, pkg, label)
                        ChildAlertReporter.publish(
                            context = this@CloudChildService,
                            type = "NEW_APP",
                            severity = "info",
                            title = "New app installed: $label",
                            detail = "A new app was installed on the child's phone.",
                            packageName = pkg,
                            label = label
                        )
                    }
                }
                delay(60_000)
            }
        }
    }

    private fun riskJson(risk: AppRisk): JSONObject = JSONObject()
        .put("pkg", risk.packageName)
        .put("label", risk.label)
        .put("minutes", risk.minutes)
        .put("night", risk.nightMinutes)
        .put("mid", risk.midnightMinutes)
        .put("launches", risk.launches)
        .put("cat", risk.category.name)
        .put("level", risk.level.name)
        .put("reason", risk.reason)

    private fun locationLoop() {
        scope.launch {
            while (isActive) {
                if (LocationSharing.enabled(this@CloudChildService)) {
                    if (hasLocationPermission()) {
                        ChildLocationProvider.requestFix(this@CloudChildService) { fix ->
                            if (fix != null) {
                                LocationSharing.markSent(this@CloudChildService, fix.timestamp)
                                CloudFamily.publishChildLocation(this@CloudChildService, fix.toJson())
                            }
                        }
                        delay(60_000)
                    } else {
                        // Consent is on but the OS permission was revoked.
                        delay(30_000)
                    }
                } else {
                    delay(30_000)
                }
            }
        }
    }

    private fun reportLoop() {
        scope.launch {
            while (isActive) {
                pushReport()
                delay(5 * 60_000L)
            }
        }
    }

    private fun pushReport() {
        val app = this@CloudChildService
        val snap = PairingManager.get(app).snapshot()
        if (!snap.paired || snap.role != PairingRole.CHILD) return
        val key = snap.familyKey ?: return
        scope.launch {
            val stats = UsageStatsHelper(app)
            val start = stats.startOfToday()
            val now = System.currentTimeMillis()
            val snapshot = runCatching {
                stats.usageSnapshot(start, now, appLimit = 14)
            }.getOrNull()
            val risks = risksOf(stats, snapshot?.apps ?: emptyList())
            val used = ((snapshot?.screenTimeMillis ?: 0L) / 60_000L).toInt()
            val switchVelocityPer10Min = snapshot?.switchVelocityPer10Min ?: 0
            val rapidBounceRatio = snapshot?.rapidBounceRatio ?: 0f
            val classification = lastClassification

            val apps = risks.map { risk ->
                UsageReportTransfer.ReportApp(
                    packageName = risk.packageName,
                    label = risk.label,
                    timeMinutes = risk.minutes,
                    launchCount = risk.launches,
                    category = risk.category.name,
                    level = risk.level.name,
                    reason = risk.reason,
                    nightMinutes = risk.nightMinutes
                )
            }

            val timeline = runCatching {
                UsageTimelineAnalyzer.buildToday(
                    now = now,
                    events = stats.queryRawEvents(start, now),
                    labeler = stats::appLabel
                )
            }.getOrDefault(emptyList())

            val records = runCatching {
                AppDatabase.getInstance(app).usageMetricsDao().getRecentRecords()
            }.getOrDefault(emptyList())

            val slouchScore = runCatching { AppDatabase.getInstance(app).postureDao().averageSlouch(start, now) ?: 0f }.getOrDefault(0f)
            val slouchCount = runCatching { AppDatabase.getInstance(app).postureDao().countAll(start, now) }.getOrDefault(0)
            val slouchedCount = runCatching { AppDatabase.getInstance(app).postureDao().countSlouched(start, now, 0.6f) }.getOrDefault(0)
            val slouchPercent = if (slouchCount > 0) ((slouchedCount * 100f) / slouchCount).toInt().coerceIn(0, 100) else 0
            val mlBundle = runCatching {
                val classifier = MlRiskClassifier(app)
                val features = MlFeatureBuilder.build(used, risks, snapshot, classification?.riskyDays ?: 0, slouchScore)
                val result = classifier.classify(features)
                val drivers = RiskExplainer.formatDrivers(RiskExplainer.explainTopDrivers(features, classifier, topK = 3))
                classifier.close()
                Pair(result.verdict, drivers)
            }.getOrNull()
            val json = UsageReportTransfer.buildReportJson(
                deviceName = android.os.Build.MODEL,
                apps = apps,
                records = records,
                deviceId = FamilySettings.deviceId(app),
                familyCode = key,
                screenTimeMinutes = used,
                dayStart = start,
                timeline = timeline,
                alerts = AppRiskClassifier.alerts(risks),
                status = classification?.status?.name ?: "HEALTHY",
                statusReasons = classification?.reasons ?: emptyList(),
                nightMinutes = classification?.nightMinutes ?: 0,
                midnightMinutes = classification?.midnightMinutes ?: 0,
                riskyDays = classification?.riskyDays ?: 0,
                newApps = RestrictedApps.newApps(app).map { "${it.label} (${it.packageName})" },
                switchVelocityPer10Min = switchVelocityPer10Min,
                rapidBounceRatio = rapidBounceRatio,
                topRiskDrivers = mlBundle?.second ?: emptyList(),
                slouchScore = slouchScore,
                slouchPercent = slouchPercent,
                mlVerdict = mlBundle?.first ?: (classification?.status?.name ?: ""),
                ruleVerdict = classification?.status?.name ?: ""
            )
            CloudFamily.publishChildReport(app, json)
        }
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, CloudChildService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }
    }
}




