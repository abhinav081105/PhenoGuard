package com.phenoguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.phenoguard.app.data.local.entity.PostureSampleEntity

@Dao
interface PostureDao {
    @Insert
    suspend fun insert(sample: PostureSampleEntity)

    @Query("SELECT AVG(slouchScore) FROM posture_samples WHERE timestamp >= :start AND timestamp < :end")
    suspend fun averageSlouch(start: Long, end: Long): Float?

    @Query("SELECT COUNT(*) FROM posture_samples WHERE timestamp >= :start AND timestamp < :end AND slouchScore >= :threshold")
    suspend fun countSlouched(start: Long, end: Long, threshold: Float = 0.6f): Int

    @Query("SELECT COUNT(*) FROM posture_samples WHERE timestamp >= :start AND timestamp < :end")
    suspend fun countAll(start: Long, end: Long): Int

    @Query("DELETE FROM posture_samples WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)
}
