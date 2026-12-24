package com.phenoguard.app.data.local.time

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.phenoguard.app.data.local.pairing.PairingManager
import com.phenoguard.app.data.local.pairing.PairingRole
import com.phenoguard.app.data.local.settings.RestrictedApps
import com.phenoguard.app.remote.cloud.ChildSnapshotStore
import com.phenoguard.app.remote.cloud.CloudChildService
import com.phenoguard.app.workers.UsageAnalysisWorker
import com.phenoguard.app.workers.WorkScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Single source of truth for "what day is it" across the whole app.
 *
 * Compose only recomposes when a state it reads changes, so a screen left open
 * overnight keeps showing yesterday's date, yesterday's chart and yesterday's
 * cached child state. This monitor watches the system date broadcasts *and* a
 * periodic tick (OEMs often suppress the broadcast), then:
 *
 *  1. exposes [today] as a StateFlow so every header/chart recomposes at rollover;
 *  2. clears per-day cooldowns and stale parent caches;
 *  3. forces a fresh daily Room analysis so the 7-day chart advances;
 *  4. restarts the child uplink so the next heartbeat uses the new day's window.
 */
object DayChangeMonitor {

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    private var appContext: Context? = null
    private var started = false

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            appContext?.let { refresh(it) }
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh(context.applicationContext)
        }
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        appContext = app

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BOOT_COMPLETED)
        }
        runCatching { app.registerReceiver(receiver, filter) }
        handler.postDelayed(ticker, TICK_INTERVAL_MS)

        // Also handles "app was killed yesterday and relaunched today".
        refresh(app)
    }

    /** Safe to call from anywhere (including UI) to force an immediate check. */
    fun refresh(context: Context) {
        val current = LocalDate.now()
        if (current == _today.value) return
        _today.value = current
        onNewDay(context.applicationContext, current)
    }

    private fun onNewDay(app: Context, day: LocalDate) {
        // 1. Per-day alert cooldowns must not leak into the new day.
        runCatching { RestrictedApps.clearDailyCooldowns(app) }
        runCatching { ChildSnapshotStore.clearDailyCooldowns(app) }

        // 2. Force today's Room record so the 7-day chart gains a bar immediately,
        //    instead of waiting for the next 2-hour periodic analysis.
        runCatching {
            WorkManager.getInstance(app).enqueueUniqueWork(
                "PhenoGuardDayRolloverAnalysis",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<UsageAnalysisWorker>().build()
            )
        }
        runCatching { WorkScheduler.scheduleDailyResetWork(app) }

        // 3. Parent must not present yesterday's child numbers as "today".
        //    Child restarts its uplink so the next 15s heartbeat carries the new
        //    local-midnight window even if the service had been killed overnight.
        when (runCatching { PairingManager.get(app).snapshot().role }.getOrDefault(PairingRole.NONE)) {
            PairingRole.CHILD -> runCatching { CloudChildService.start(app) }
            PairingRole.PARENT -> runCatching { ChildSnapshotStore.clearForNewDay(app) }
            PairingRole.NONE -> Unit
        }
    }

    private const val TICK_INTERVAL_MS = 30_000L
}
