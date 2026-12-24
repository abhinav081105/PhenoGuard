package com.phenoguard.app.admin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.data.local.settings.WellbeingSettings
import com.phenoguard.app.notifications.PhenoNotifications
import com.phenoguard.app.service.ChildModeService

/**
 * Backup enforcement path: fires when the session expires while the app is in
 * the background or the foreground service was killed. Clears the session,
 * notifies both audiences and locks the phone when Device Admin is active.
 */
class ChildModeLockReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CHILD_EXPIRED) return

        val wasActive = GuardianSettings.childModeActive(context)
        GuardianSettings.endChildMode(context)
        ChildModeService.stop(context)

        if (wasActive) {
            PhenoNotifications.childTimeUp(context)
            val limit = WellbeingSettings.dailyGoalMinutes(context)
            PhenoNotifications.parentLimitReached(context, limit, limit)
        }
        DeviceAdminHelper.lockNow(context)
    }

    companion object {
        const val ACTION_CHILD_EXPIRED = "com.phenoguard.app.ACTION_CHILD_MODE_EXPIRED"
    }
}
