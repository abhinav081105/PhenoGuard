package com.phenoguard.app.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.phenoguard.app.notifications.PhenoNotifications

/**
 * Device Admin entry point used only for force-lock on child-mode expiry.
 *
 * It also implements tamper detection: Android cannot stop the device owner
 * from removing an admin, but it does call back here, which is how the parent
 * gets told that enforcement was switched off.
 */
class PhenoGuardAdmin : DeviceAdminReceiver() {

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        TamperGuard.recordDisableRequested(context)
        return "Child mode limits will stop working until Device Admin is enabled again. " +
            "A parent will be told about this."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        TamperGuard.recordAdminDisabled(context)
        PhenoNotifications.parentTamperDetected(
            context,
            "Device Admin was disabled, so Child Mode can no longer lock the phone."
        )
    }

    override fun onEnabled(context: Context, intent: Intent) {
        TamperGuard.acknowledge(context)
    }
}
