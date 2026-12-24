package com.phenoguard.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.phenoguard.app.MainActivity
import com.phenoguard.app.R

/**
 * All local notifications in one place.
 *
 * There is no push service: every notification here is raised by the device
 * that observes the event, which is why the parent-side alert appears when the
 * parent's own phone is the enforcing device.
 */
object PhenoNotifications {

    const val CHANNEL_CHILD_MODE = "child_mode"
    const val CHANNEL_PARENT_ALERTS = "parent_alerts"

    private const val ID_TIME_WARNING = 2101
    private const val ID_TIME_UP = 2102
    private const val ID_PARENT_ALERT = 2201
    private const val ID_TAMPER = 2202
    private const val ID_BEDTIME = 2103

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHILD_MODE,
                "Child mode",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Time remaining, gentle warnings and bedtime."
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PARENT_ALERTS,
                "Parent alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Limit reached, bedtime and tamper alerts."
            }
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun post(
        context: Context,
        id: Int,
        channel: String,
        title: String,
        body: String,
        ongoing: Boolean = false
    ) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_wind_down)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context))
            .setOngoing(ongoing)
            .setPriority(
                if (channel == CHANNEL_PARENT_ALERTS) NotificationCompat.PRIORITY_DEFAULT
                else NotificationCompat.PRIORITY_LOW
            )
            .setAutoCancel(!ongoing)
            .build()

        runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
        }
    }

    /** Gentle, non-alarming warning on the child device. */
    fun childTimeWarning(context: Context, minutesLeft: Int) {
        post(
            context,
            ID_TIME_WARNING,
            CHANNEL_CHILD_MODE,
            "About $minutesLeft minutes left",
            "A good moment to finish what you are doing and wrap up."
        )
    }

    fun childTimeUp(context: Context) {
        post(
            context,
            ID_TIME_UP,
            CHANNEL_CHILD_MODE,
            "Screen time finished",
            "That is all the time for this session. Ask a parent if you need more."
        )
    }

    fun bedtimeStarted(context: Context, window: String) {
        post(
            context,
            ID_BEDTIME,
            CHANNEL_CHILD_MODE,
            "Bedtime",
            "The phone rests during $window. See you in the morning."
        )
    }

    /** Parent-facing alert when a limit or schedule fires on this device. */
    fun parentLimitReached(context: Context, usedMinutes: Int, limitMinutes: Int) {
        post(
            context,
            ID_PARENT_ALERT,
            CHANNEL_PARENT_ALERTS,
            "Daily limit reached",
            "$usedMinutes minutes used of a $limitMinutes minute limit. " +
                "Child mode has ended and the phone requires the parent PIN."
        )
    }

    fun parentTamperDetected(context: Context, detail: String) {
        post(
            context,
            ID_TAMPER,
            CHANNEL_PARENT_ALERTS,
            "Protection was switched off",
            "$detail\nRe-open PhenoGuard and enable Device Admin again."
        )
    }
}
