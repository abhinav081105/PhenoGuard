package com.phenoguard.app.data.local.settings

import android.content.Context

/**
 * Parent-defined restricted apps (module 5.2). Stored locally and mirrored to
 * the child device over the paired Firebase channel, so alerts work even if
 * the policy-code transfer was not used.
 */
object RestrictedApps {
    private const val PREFS = "phenoguard_restricted_apps"
    private const val KEY_PACKAGES = "packages"
    private const val KEY_NEW_APPS = "new_apps"
    private const val KEY_KNOWN_PACKAGES = "known_packages"
    private const val KEY_LAST_ALERT = "last_alert_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_PACKAGES, emptySet()) ?: emptySet()

    fun contains(context: Context, packageName: String): Boolean =
        packageName in all(context)

    fun replace(context: Context, packages: Collection<String>) {
        prefs(context).edit().putStringSet(KEY_PACKAGES, packages.toSet()).apply()
    }

    fun add(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        replace(context, all(context) + packageName.trim())
    }

    fun remove(context: Context, packageName: String) {
        replace(context, all(context) - packageName)
    }

    data class NewApp(val packageName: String, val label: String, val installedAt: Long) {
        fun asJson(): String = org.json.JSONObject()
            .put("pkg", packageName)
            .put("label", label)
            .put("at", installedAt)
            .toString()
    }

    /** Newly installed app log (module 1.5), newest first. */
    fun newApps(context: Context): List<NewApp> = buildList {
        val raw = prefs(context).getString(KEY_NEW_APPS, null) ?: return@buildList
        runCatching {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                add(
                    NewApp(
                        packageName = item.optString("pkg"),
                        label = item.optString("label", item.optString("pkg")),
                        installedAt = item.optLong("at", 0L)
                    )
                )
            }
        }
    }.sortedByDescending { it.installedAt }

    /** Last scanned set of installed user apps; seeds on the first scan. */
    fun knownPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_KNOWN_PACKAGES, null) ?: emptySet()

    /**
     * Compares the current installed-app set with the last scan. The first scan
     * only seeds the baseline so a fresh install does not report every existing
     * app as "new". Returns packages that appeared since the previous scan.
     */
    fun detectNewInstalls(context: Context, installed: Collection<String>): Set<String> {
        val current = installed.toSet()
        val known = knownPackages(context)
        prefs(context).edit().putStringSet(KEY_KNOWN_PACKAGES, current).apply()
        if (known.isEmpty()) return emptySet()
        return current - known
    }

    fun recordNewApp(context: Context, packageName: String, label: String) {
        if (packageName.isBlank() || packageName == context.packageName) return
        val existing = newApps(context).filterNot { it.packageName == packageName }
        val updated = listOf(NewApp(packageName, label, System.currentTimeMillis())) + existing
        val arr = org.json.JSONArray()
        updated.take(30).forEach { arr.put(org.json.JSONObject(it.asJson())) }
        prefs(context).edit().putString(KEY_NEW_APPS, arr.toString()).apply()
    }

    fun recentlyAlerted(context: Context, packageName: String, windowMillis: Long = 60_000L): Boolean {
        val last = prefs(context).getLong(KEY_LAST_ALERT + packageName, 0L)
        return System.currentTimeMillis() - last < windowMillis
    }

    fun markAlerted(context: Context, packageName: String) {
        prefs(context).edit().putLong(KEY_LAST_ALERT + packageName, System.currentTimeMillis()).apply()
    }

    fun clearDailyCooldowns(context: Context) {
        val editor = prefs(context).edit()
        prefs(context).all.keys.filter { it.startsWith(KEY_LAST_ALERT) }.forEach { editor.remove(it) }
        editor.apply()
    }
}
