package com.phenoguard.app

import android.app.Application
import android.content.Context
import android.os.StrictMode
import android.util.Log
import com.phenoguard.app.debug.MainThreadWatchdog
import com.phenoguard.app.workers.WorkScheduler

/**
 * Application class that bootstraps background work and any global initialisation.
 * Ensures the periodic UsageAnalysisWorker is scheduled exactly once on first launch.
 */
class PhenoGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "PhenoGuardApp initializing...")

        // Day rollover must refresh UI state, caches and background work even when
        // the app was left open overnight or the OEM suppressed the date broadcast.
        com.phenoguard.app.data.local.time.DayChangeMonitor.start(this)

        val debuggable =
            (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) {
            // Any disk or network call on the main thread is logged with its stack.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            )
            MainThreadWatchdog.start()
        }

        // Parent/Child test builds open straight into the right dashboard and
        // are already paired to the shared demo family, so both can be exercised
        // on one device without repeating the pairing ceremony.
        applyPresetRole(this)

        // Every SharedPreferences file costs a synchronous disk read the first
        // time it is touched. Warm the ones the first screen needs on a worker
        // thread so they are already parsed when composition asks for them.
        Thread({
            runCatching { warmUpPreferences(this) }
        }, "pheno-prefs-warmup").apply { isDaemon = true }.start()

        // Schedule the periodic background work for feature extraction and inference.
        WorkScheduler.schedulePeriodicWork(this)
        // Module 6.3: keep usage counters and alert cooldowns fresh each midnight.
        runCatching { WorkScheduler.scheduleDailyResetWork(this) }
    }

    /**
     * The `parent` and `child` flavours are debug/demo builds: they seed the role and
     * pairing state once, only when the device has no onboarding data yet. This
     * keeps upgrades safe (an existing profile is never overwritten) while the
     * two APKs can be installed side by side and talk through the same family.
     *
     * Release builds must never auto-seed demo pairing; they start with clean onboarding.
     */
    private fun applyPresetRole(app: Application) {
        if (!BuildConfig.DEBUG) return

        val (userRole, pairingRole) = when (BuildConfig.PRESET_ROLE) {
            "PARENT" -> com.phenoguard.app.data.local.onboarding.UserRole.PARENT_PAIRED to
                com.phenoguard.app.data.local.pairing.PairingRole.PARENT
            "CHILD" -> com.phenoguard.app.data.local.onboarding.UserRole.CHILD to
                com.phenoguard.app.data.local.pairing.PairingRole.CHILD
            else -> return
        }

        val onboarding = app.getSharedPreferences("phenoguard_onboarding", Context.MODE_PRIVATE)
        if (!onboarding.getBoolean("onboarding_complete", false)) {
            onboarding.edit()
                .putString("user_role", userRole.name)
                .putBoolean("onboarding_complete", true)
                .apply()
        }

        val familyKey = BuildConfig.DEMO_FAMILY_KEY
        if (familyKey.isBlank()) return
        val pairing = app.getSharedPreferences("phenoguard_pairing", Context.MODE_PRIVATE)
        if (pairing.getString("family_key", null) == null) {
            pairing.edit()
                .putString("role", pairingRole.name)
                .putString("family_key", familyKey)
                .putString(
                    "peer",
                    if (pairingRole == com.phenoguard.app.data.local.pairing.PairingRole.CHILD)
                        "Parent device" else "Child device"
                )
                .putLong("paired_at", System.currentTimeMillis())
                .apply()
        }
    }

    private fun warmUpPreferences(app: Application) {
        com.phenoguard.app.ui.theme.ThemePreferences.get(app).mode
        com.phenoguard.app.data.local.onboarding.OnboardingPrefs.get(app).onboardingState
        com.phenoguard.app.data.local.pairing.PairingManager.get(app).snapshot()
        com.phenoguard.app.data.local.settings.GuardianSettings.hasProfile(app)
        com.phenoguard.app.data.local.settings.WellbeingSettings.dailyGoalMinutes(app)
        com.phenoguard.app.data.local.settings.FamilySettings.deviceId(app)
        runCatching { com.phenoguard.app.data.local.database.AppDatabase.getInstance(app) }
    }

    companion object {
        private const val TAG = "PhenoGuardApp"
    }
}
