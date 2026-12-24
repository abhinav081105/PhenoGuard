package com.phenoguard.app.remote.cloud

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R
import com.phenoguard.app.data.local.alerts.AlertLog
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.transfer.UsageReportTransfer
import com.phenoguard.app.domain.classify.UsageStatus
import com.phenoguard.app.domain.risk.AppRisk
import com.phenoguard.app.domain.risk.RiskLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Parent-side background listener. Watches the child's Firebase node and posts
 * warning / urgent alerts even if PhenoGuard is closed. Every alert carries
 * the app, duration, time and severity and is written to the history database.
 */
class ParentAlertService : Service() {
    private val scope = CoroutineScope(Dispatchers.IO + Job())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground()
        listen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForeground() {
        val channelId = "parent_listener"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "Child monitoring",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val intent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("PhenoGuard")
            .setContentText("Watching your child for safety alerts")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(202, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(202, notif)
        }
    }

    private fun listen() {
        val snap = PairingManager.get(this).snapshot()
        if (!snap.paired || snap.role != PairingRole.PARENT) {
            stopSelf()
            return
        }

        // Immediate detailed events from the child: restricted app, new app,
        // Healthy/Good/Risky/Needs Action verdict and weekly escalation.
        scope.launch {
            CloudFamily.listenChildAlerts(this@ParentAlertService).collect { raw ->
                runCatching { handleEvent(raw) }
            }
        }

        // The 15-second heartbeat keeps the cached dashboard fresh.
        scope.launch {
            CloudFamily.listenChildState(this@ParentAlertService).collect { raw ->
                runCatching { ChildSnapshotStore.saveState(this@ParentAlertService, raw) }
            }
        }

        // The five-minute report is a backstop for critical apps.
        scope.launch {
            CloudFamily.listenChildReport(this@ParentAlertService).collect { raw ->
                runCatching { ChildSnapshotStore.saveReport(this@ParentAlertService, raw) }
                val detail = UsageReportTransfer.parseReportJson(raw) ?: return@collect
                val critical = detail.alerts
                    .filter {
                        it.level.rank >= RiskLevel.CRITICAL.rank ||
                            it.category.name == "ADULT"
                    }
                    .sortedByDescending { it.minutes }
                if (critical.isNotEmpty()) postCriticalFromReport(critical.first(), detail.alertsAt)
            }
        }
    }

    private fun handleEvent(raw: String) {
        val json = JSONObject(raw)
        val ts = json.optLong("ts", 0L)
        val seenKey = "event:$ts"
        if (ts <= 0L || ChildSnapshotStore.lastAlertAt(this, seenKey) != 0L) return
        ChildSnapshotStore.markAlert(this, seenKey, ts)

        val severity = json.optString("severity", "warning").ifEmpty { "warning" }
        val type = json.optString("type", "ALERT")
        val title = json.optString("title", "Child safety alert")
        val label = json.optString("label", "")
        val pkg = json.optString("pkg", "")
        val minutes = json.optInt("minutes", 0)
        val body = json.optString("body", "").ifEmpty {
            "App: ${label.ifEmpty { pkg }}. ${minutes} min today at ${timeOf(ts)}. Severity: $severity."
        }

        postAlert(
            title = title,
            body = body,
            severity = severity,
            type = type,
            packageName = pkg,
            label = label,
            durationMinutes = minutes
        )
    }

    private fun postCriticalFromReport(alert: AppRisk, alertsAt: Map<String, Long>) {
        val key = "report:${alert.packageName}"
        if (System.currentTimeMillis() - ChildSnapshotStore.lastAlertAt(this, key) < 5 * 60_000L) return
        ChildSnapshotStore.markAlert(this, key)
        val at = alertsAt[alert.packageName] ?: System.currentTimeMillis()
        postAlert(
            title = "Needs Action: ${alert.label}",
            body = detailBody(alert.label, alert.minutes, alert.reason, at, "URGENT"),
            severity = "urgent",
            type = "CRITICAL_APP",
            packageName = alert.packageName,
            label = alert.label,
            durationMinutes = alert.minutes
        )
    }

    private fun detailBody(label: String, minutes: Int, reason: String, at: Long, severity: String): String =
        buildString {
            if (label.isNotBlank()) append("App: $label. ")
            if (minutes > 0) append("$minutes min today. ")
            if (reason.isNotBlank()) append(reason.removeSuffix(".").replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            }).append(". ")
            append("At ${timeOf(at)}. Severity: $severity.")
        }

    private fun timeOf(timestamp: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

    private fun postAlert(
        title: String,
        body: String,
        severity: String,
        type: String,
        packageName: String = "",
        label: String = "",
        durationMinutes: Int = 0
    ) {
        val urgent = severity.equals("urgent", ignoreCase = true) ||
            severity.equals(UsageStatus.NEEDS_ACTION.name, ignoreCase = true) ||
            severity.equals("critical", ignoreCase = true)
        val channelId = when {
            urgent -> "parent_urgent"
            severity.equals("warning", ignoreCase = true) ||
                severity.equals(UsageStatus.RISKY.name, ignoreCase = true) -> "parent_warning"
            else -> "parent_info"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = when (channelId) {
                "parent_urgent" -> "Urgent safety alerts"
                "parent_warning" -> "Usage warnings"
                else -> "Child activity"
            }
            val importance = when (channelId) {
                "parent_urgent" -> NotificationManager.IMPORTANCE_HIGH
                "parent_warning" -> NotificationManager.IMPORTANCE_DEFAULT
                else -> NotificationManager.IMPORTANCE_LOW
            }
            val ch = NotificationChannel(channelId, name, importance).apply {
                description = "Child usage and safety alert with app, duration and time"
                if (urgent) enableVibration(true)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra("open_alerts", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            this,
            title.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setPriority(
                when (channelId) {
                    "parent_urgent" -> NotificationCompat.PRIORITY_HIGH
                    "parent_warning" -> NotificationCompat.PRIORITY_DEFAULT
                    else -> NotificationCompat.PRIORITY_LOW
                }
            )
            .setAutoCancel(true)
            .apply { if (urgent) setDefaults(NotificationCompat.DEFAULT_VIBRATE) }
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(9001 + (title.hashCode() and 0x7fffffff) % 1000, notif)
        }
        scope.launch {
            AlertLog.log(
                context = this@ParentAlertService,
                severity = severity.uppercase(Locale.getDefault()),
                type = type,
                title = title,
                body = body,
                packageName = packageName,
                label = label,
                durationMinutes = durationMinutes
            )
        }
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, ParentAlertService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ParentAlertService::class.java))
        }
    }
}
