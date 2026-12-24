package com.phenoguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local-only posture signal sample. Stores only a normalized float score.
 * No camera image/frame is ever persisted.
 */
@Entity(tableName = "posture_samples")
data class PostureSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val slouchScore: Float,
    val packageName: String = ""
)
