package com.phenoguard.app.data.local.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline buffer for the Firebase bridge (module 6.2).
 *
 * State and report entries are coalesced by key — only the newest one matters —
 * while individual alerts are kept so none are lost while offline.
 */
object CloudOutbox {
    private const val PREFS = "phenoguard_cloud_outbox"
    private const val KEY_ITEMS = "items"
    private const val MAX_ITEMS = 60

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Pending(val key: String, val payload: String, val enqueuedAt: Long)

    fun all(context: Context): List<Pending> {
        val raw = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    add(
                        Pending(
                            key = item.optString("key"),
                            payload = item.optString("payload"),
                            enqueuedAt = item.optLong("at", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun enqueue(context: Context, key: String, payload: String) {
        if (payload.isBlank()) return
        val coalesce = key == "state" || key == "report"
        val kept = all(context).filterNot { it.key == key }.toMutableList()
        kept.add(Pending(key, payload, System.currentTimeMillis()))
        val arr = JSONArray()
        kept.takeLast(MAX_ITEMS).forEach {
            arr.put(JSONObject().put("key", it.key).put("payload", it.payload).put("at", it.enqueuedAt))
        }
        prefs(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
        if (coalesce) Unit
    }

    fun ack(context: Context, key: String) {
        val remaining = all(context).filterNot { it.key == key }
        val arr = JSONArray()
        remaining.forEach {
            arr.put(JSONObject().put("key", it.key).put("payload", it.payload).put("at", it.enqueuedAt))
        }
        prefs(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    /**
     * Re-sends buffered payloads through [publish]; entries are removed once
     * handed off. The buffer is cleared *before* publishing so that an item
     * which fails again during the drain can re-enqueue itself and survive for
     * the next attempt — clearing afterwards silently dropped those retries.
     */
    fun drain(context: Context, publish: (String, String) -> Unit): Int {
        val pending = all(context)
        if (pending.isEmpty()) return 0
        prefs(context).edit().remove(KEY_ITEMS).commit()
        pending.forEach { item ->
            runCatching { publish(item.key, item.payload) }
        }
        return pending.size
    }

    fun count(context: Context): Int = all(context).size

    fun clear(context: Context) = prefs(context).edit().remove(KEY_ITEMS).apply()
}
