package com.phenoguard.app.admin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.settings.GuardianSettings
import com.phenoguard.app.remote.cloud.CloudChildService
import com.phenoguard.app.service.ChildModeService

/**
 * After a reboot re-arms Child-Mode enforcement: re-schedules the expiry
 * alarm and restarts the foreground service if a session was in progress.
 * A paired child also reconnects online supervision.
 */
class BootAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val snap = PairingManager.get(context).snapshot()
        if (snap.paired && snap.role == PairingRole.CHILD) {
            runCatching { CloudChildService.start(context) }
        }
        if (!GuardianSettings.childModeActive(context)) return
        ChildModeService.start(context)
        ChildModeAlarm.schedule(context)
    }
}