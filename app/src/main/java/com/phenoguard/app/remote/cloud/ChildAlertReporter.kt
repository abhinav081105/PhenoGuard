package com.phenoguard.app.remote.cloud

import android.content.Context
import com.phenoguard.app.data.local.alerts.AlertLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Child-side event reporter. Sends a timestamped alert through the paired
 * Firebase channel immediately (not on the five-minute report cadence) and
 * keeps a local copy in the history database.
 */
object ChildAlertReporter {

    /** warning = Risky, urgent = Needs Action / restricted app. */
    fun publish(
        context: Context,
        type: String,
        severity: String,
        title: String,
        detail: String,
        packageName: String = "",
        label: String = "",
        durationMinutes: Int = 0
    ) {
        val at = System.currentTimeMillis()
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))
        val body = buildString {
            if (label.isNotEmpty()) append("App: $label. ")
            if (durationMinutes > 0) append("$durationMinutes min today. ")
            append(detail)
            append(" At $time.")
        }
        val json = JSONObject()
            .put("type", type)
            .put("severity", severity)
            .put("title", title)
            .put("body", body)
            .put("pkg", packageName)
            .put("label", label)
            .put("minutes", durationMinutes)
            .put("time", time)
            .put("ts", at)
        CloudFamily.publishChildAlert(context, json.toString())
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            AlertLog.log(
                context = context,
                severity = severity,
                type = type,
                title = title,
                body = body,
                packageName = packageName,
                label = label,
                durationMinutes = durationMinutes,
                timestamp = at
            )
        }
    }
}
