package com.phenoguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.phenoguard.app.data.local.entity.SharedReportEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SharedReportDao {

    @Insert
    suspend fun insert(report: SharedReportEntity)

    @Query("SELECT * FROM shared_reports ORDER BY generatedAt DESC")
    fun getAllFlow(): Flow<List<SharedReportEntity>>

    @Query("SELECT * FROM shared_reports")
    suspend fun getAll(): List<SharedReportEntity>

    @Query("SELECT COUNT(*) FROM shared_reports")
    suspend fun count(): Int

    @Query("DELETE FROM shared_reports")
    suspend fun clearAll()
}