package com.phenoguard.app.workers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.domain.model.RiskTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offline wind-down nudge. Fires at the user's bedtime and posts a local
 * notification summarising today's on-device screen time and risk tier.
 * Zero network — everything is read from the local Room database.
 */
class WindDownWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext

        if (!WellbeingSettings.windDownEnabled(context)) {
            return@withContext Result.success()
        }

        val bedtime = WellbeingSettings.bedtimeMinutes(context)
        if (bedtime < 0) {
            return@withContext Result.success()
        }

        val record = runCatching {
            AppDatabase.getInstance(context).usageMetricsDao().getLatestRecord()
        }.getOrNull()

        val tierName = record?.getRiskTier()?.displayName ?: "Unknown"
        val body = if (record == null) {
            "It's ${minutesToClock(bedtime)} — time to start winding down."
        } else {
            val tierWord = when (record.getRiskTier()) {
                RiskTier.HIGH_CONCERN -> "high"
                RiskTier.PROBLEMATIC -> "moderate"
                else -> "low"
            }
            "It's ${minutesToClock(bedtime)}. Today: ${formatMinutes(record.totalScreenTimeMinutes)} screen time, ${tierWord} risk (${record.riskProbabilityPercent}%)."
        }

        postNotification(context, body)
        Result.success()
    }

    private fun postNotification(context: Context, body: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Wind-Down Nudges",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }

        val openIntent = Intent(context, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wind_down)
            .setContentTitle("Time to wind down")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        try {
            manager.notify(1001, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS was revoked — do nothing.
        }
    }

    companion object {
        private const val CHANNEL_ID = "phenoguard_wind_down"
    }

    private fun formatMinutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    private fun minutesToClock(minutes: Int): String {
        val h24 = minutes / 60
        val h12 = (h24 % 12).let { if (it == 0) 12 else it }
        val min = minutes % 60
        val ampm = if (h24 < 12) "AM" else "PM"
        return "$h12:${min.toString().padStart(2, '0')} $ampm"
    }
}