package com.phenoguard.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R
import com.phenoguard.app.admin.ChildModeAlarm
import com.phenoguard.app.admin.DeviceAdminHelper
import com.phenoguard.app.data.local.schedule.BedtimeSchedule
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.notifications.PhenoNotifications

/**
 * Foreground service that keeps Child Mode alive and enforces it.
 *
 * Responsibilities, in order of importance:
 *  1. Lock the device the moment a session runs out (needs Device Admin).
 *  2. Post the gentle 15- and 5-minute warnings exactly once per session.
 *  3. Apply the bedtime window.
 *  4. Keep the status-bar countdown accurate.
 *
 * It is the primary enforcement path; [ChildModeAlarm] is the backup for when
 * the process has been killed.
 */
class ChildModeService : Service() {

    companion object {
        private const val CHANNEL_ID = "child_mode"
        private const val NOTIFICATION_ID = 2001

        fun start(context: Context) {
            val intent = Intent(context, ChildModeService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ChildModeService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val context = this@ChildModeService
            if (!GuardianSettings.childModeActive(context)) {
                stopSelf()
                return
            }

            val remaining = GuardianSettings.childRemainingMillis(context)
            val minutesLeft = (remaining / 60_000L).toInt()
            updateNotification(remaining)

            // Gentle warnings, each fired once per session.
            if (minutesLeft in 1..15 && GuardianSettings.shouldWarn(context, 15)) {
                GuardianSettings.markWarned(context, 15)
                PhenoNotifications.childTimeWarning(context, minutesLeft)
            }
            if (minutesLeft in 1..5 && GuardianSettings.shouldWarn(context, 5)) {
                GuardianSettings.markWarned(context, 5)
                PhenoNotifications.childTimeWarning(context, minutesLeft)
            }

            // Bedtime window: lock once per nightly window.
            if (BedtimeSchedule.isActiveNow(context) && !BedtimeSchedule.alreadyLocked(context)) {
                BedtimeSchedule.markLocked(context)
                val window = BedtimeSchedule.describe(
                    WellbeingSettings.bedtimeStartMinutes(context),
                    WellbeingSettings.bedtimeEndMinutes(context)
                )
                PhenoNotifications.bedtimeStarted(context, window)
                DeviceAdminHelper.lockNow(context)
            }

            if (remaining <= 0L) {
                enforceExpiry(timedOut = true)
                return
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        PhenoNotifications.ensureChannels(this)
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(0L))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(ticker)
        val remaining = GuardianSettings.childRemainingMillis(this)
        updateNotification(remaining)
        if (remaining <= 0L || !GuardianSettings.childModeActive(this)) {
            enforceExpiry(timedOut = true)
            return START_NOT_STICKY
        }
        handler.postDelayed(ticker, 500L)
        return START_STICKY
    }

    /**
     * Ends the session once, tells both audiences, and locks the phone.
     * Called by the ticker, by onStartCommand on a stale session, and by the
     * alarm receiver.
     */
    private fun enforceExpiry(timedOut: Boolean) {
        val limited = timedOut && GuardianSettings.shouldWarn(this, 0)
        GuardianSettings.markWarned(this, 0)
        GuardianSettings.endChildMode(this)
        ChildModeAlarm.cancel(this)

        if (limited) {
            val limit = WellbeingSettings.dailyGoalMinutes(this)
            PhenoNotifications.childTimeUp(this)
            // The parent-facing alert is raised on the device that enforced.
            PhenoNotifications.parentLimitReached(this, limit, limit)
        }

        DeviceAdminHelper.lockNow(this)
        handler.removeCallbacks(ticker)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Child Mode",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Shows how much Child Mode time remains." }
            )
        }
    }

    private fun updateNotification(remaining: Long) {
        val nm = getSystemService(NotificationManager::class.java)
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(remaining)) }
    }

    private fun buildNotification(remaining: Long): Notification {
        val seconds = (remaining / 1000L).coerceAtLeast(0L)
        val openIntent = Intent(this, MainActivity::class.java)
        val contentIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val low = remaining in 1..15 * 60_000L
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wind_down)
            .setContentTitle(if (low) "Almost time" else "Child Mode active")
            .setContentText(
                if (remaining > 0L) {
                    "%02d:%02d remaining".format(seconds / 60, seconds % 60)
                } else {
                    "Time's up"
                }
            )
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .build()
    }
}
