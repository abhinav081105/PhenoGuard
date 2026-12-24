package com.phenoguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.phenoguard.app.data.local.entity.UsageRecordEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object providing reactive Flow streams for the Jetpack Compose dashboard.
 */
@Dao
interface UsageMetricsDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateRecord(record: UsageRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<UsageRecordEntity>)

    @Query("SELECT * FROM daily_usage_records ORDER BY timestamp DESC LIMIT 1")
    fun getLatestRecordFlow(): Flow<UsageRecordEntity?>

    @Query("SELECT * FROM daily_usage_records ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestRecord(): UsageRecordEntity?

    @Query("SELECT * FROM daily_usage_records ORDER BY timestamp DESC LIMIT 7")
    fun getPastWeekRecordsFlow(): Flow<List<UsageRecordEntity>>

    @Query("SELECT * FROM daily_usage_records ORDER BY timestamp DESC LIMIT 14")
    suspend fun getRecentRecords(): List<UsageRecordEntity>

    @Query("SELECT COUNT(*) FROM daily_usage_records")
    suspend fun countAll(): Int

    @Query("SELECT * FROM daily_usage_records ORDER BY timestamp ASC")
    suspend fun getAllRecords(): List<UsageRecordEntity>

    @Query("DELETE FROM daily_usage_records")
    suspend fun clearAll()

    @Query("DELETE FROM daily_usage_records WHERE isDemoRecord = 1")
    suspend fun clearDemoRecords()
}
