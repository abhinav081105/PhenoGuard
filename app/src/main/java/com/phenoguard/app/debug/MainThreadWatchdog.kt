package com.phenoguard.app.debug

import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Debug-only watchdog.
 *
 * Posts a heartbeat to the main looper every few seconds. If the heartbeat does
 * not run, the main thread is blocked, so its stack is printed to logcat — that
 * is the difference between "the app is slow" and "the app is deadlocked", and
 * it is the quickest way to find a main-thread blocking call in the field.
 */
object MainThreadWatchdog {

    private const val TAG = "PhenoWatchdog"
    private const val INTERVAL_MS = 3000L

    private var started = false

    fun start() {
        if (started) return
        started = true

        val handler = Handler(Looper.getMainLooper())
        val mainThread = Looper.getMainLooper().thread
        var lastBeat = System.currentTimeMillis()

        val beat = object : Runnable {
            override fun run() {
                lastBeat = System.currentTimeMillis()
                handler.postDelayed(this, INTERVAL_MS)
            }
        }
        handler.postDelayed(beat, INTERVAL_MS)

        Thread({
            while (true) {
                Thread.sleep(INTERVAL_MS)
                val stalledFor = System.currentTimeMillis() - lastBeat
                if (stalledFor > INTERVAL_MS * 2) {
                    Log.e(TAG, "main thread has not ticked for ${stalledFor}ms; state=${mainThread.state}")
                    mainThread.stackTrace.take(25).forEach { frame ->
                        Log.e(TAG, "    at $frame")
                    }
                }
            }
        }, "pheno-watchdog").apply { isDaemon = true }.start()
    }
}
