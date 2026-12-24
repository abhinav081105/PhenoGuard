package com.phenoguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Persistent alert history (module 3.6) with timestamp, details and severity. */
@Entity(tableName = "alerts")
data class AlertEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val timestamp: Long,
    val severity: String,
    val type: String,
    val packageName: String = "",
    val label: String = "",
    val title: String,
    val body: String,
    val durationMinutes: Int = 0
)
