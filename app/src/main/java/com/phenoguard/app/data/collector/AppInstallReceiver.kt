package com.phenoguard.app.data.collector

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.remote.cloud.ChildAlertReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Detects newly installed apps on the child's phone (module 1.5). */
class AppInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_PACKAGE_ADDED) return
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (pkg.isBlank() || pkg == context.packageName || pkg.startsWith("android.")) return
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

        RestrictedApps.recordNewApp(context, pkg, label)
        ChildAlertReporter.publish(
            context = context,
            type = "NEW_APP",
            severity = "info",
            title = "New app installed: $label",
            detail = "A new app was installed on the child's phone.",
            packageName = pkg,
            label = label
        )
    }
}
