package com.phenoguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "shared_reports")
data class SharedReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val deviceName: String,
    val generatedAt: Long,
    val jsonContent: String,
    val deviceId: String = "",
    val familyCode: String? = null
)