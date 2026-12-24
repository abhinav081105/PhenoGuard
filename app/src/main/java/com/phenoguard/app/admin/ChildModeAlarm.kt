package com.phenoguard.app.admin

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.phenoguard.app.data.local.settings.GuardianSettings

/**
 * Schedules/cancels the Child-Mode expiry alarm. Prefers an exact alarm
 * (needs SCHEDULE_EXACT_ALARM / API 31+); falls back to an inexact alarm.
 */
object ChildModeAlarm {

    private const val REQUEST_CODE = 1001

    fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ChildModeLockReceiver::class.java)
            .setAction(ChildModeLockReceiver.ACTION_CHILD_EXPIRED)
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context) {
        val endAt = GuardianSettings.childEndAt(context)
        if (endAt <= 0L) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context)
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            am.canScheduleExactAlarms()
        try {
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            }
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
        }
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(context))
    }
}