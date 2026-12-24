package com.phenoguard.app.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Best-effort Device-Admin helpers. Everything degrades gracefully when not admin.
 *
 * Known OS limitations (documented for the viva):
 *  - Uninstalling/reinforcing requires deactivating the admin first, which adds
 *    friction against a child uninstalling the app to escape Child Mode.
 *  - Android Safe Mode disables all Device Admins by design, so a child can
 *    boot into Safe Mode to bypass force-lock. This is an OS-level limitation,
 *    not an app bug — the app surfaces it in the Family screen. A device-owner
 *    (kiosk) ADB provisioning would harden this.
 *  - A reinstalled app loses admin status (expected OS behavior); the Family
 *    screen shows a one-tap re-activation banner.
 */
object DeviceAdminHelper {

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context, PhenoGuardAdmin::class.java)

    private fun manager(context: Context): DevicePolicyManager =
        context.getSystemService(DevicePolicyManager::class.java)

    fun isAdminActive(context: Context): Boolean =
        runCatching { manager(context).isAdminActive(adminComponent(context)) }.getOrDefault(false)

    fun lockNow(context: Context): Boolean = runCatching {
        val m = manager(context)
        if (m.isAdminActive(adminComponent(context))) {
            m.lockNow()
            true
        } else false
    }.getOrDefault(false)

    fun activationIntent(context: Context): Intent {
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent(context))
        intent.putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "Lets PhenoGuard lock the phone when Child Mode time runs out."
        )
        return intent
    }
}