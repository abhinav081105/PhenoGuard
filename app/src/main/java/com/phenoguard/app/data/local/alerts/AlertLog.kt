package com.phenoguard.app.data.local.alerts

import android.content.Context
import com.phenoguard.app.data.local.database.AppDatabase
import com.phenoguard.app.data.local.entity.AlertEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Single write path for the alert history database (module 3.6). */
object AlertLog {
    suspend fun log(
        context: Context,
        severity: String,
        type: String,
        title: String,
        body: String,
        packageName: String = "",
        label: String = "",
        durationMinutes: Int = 0,
        timestamp: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        runCatching {
            AppDatabase.getInstance(context).alertDao().insert(
                AlertEntity(
                    timestamp = timestamp,
                    severity = severity,
                    type = type,
                    packageName = packageName,
                    label = label,
                    title = title,
                    body = body,
                    durationMinutes = durationMinutes
                )
            )
        }
    }
}
