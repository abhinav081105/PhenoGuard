package com.phenoguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.phenoguard.app.data.local.entity.MoodEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MoodDao {

    @Insert
    suspend fun insert(entry: MoodEntryEntity)

    @Query("SELECT * FROM mood_entries ORDER BY timestamp DESC LIMIT 1")
    fun getLatestFlow(): Flow<MoodEntryEntity?>

    @Query("SELECT * FROM mood_entries ORDER BY timestamp DESC")
    suspend fun getAllNow(): List<MoodEntryEntity>

    @Query("SELECT * FROM mood_entries ORDER BY timestamp DESC")
    fun getAllFlow(): Flow<List<MoodEntryEntity>>

    @Query("SELECT COUNT(*) FROM mood_entries")
    suspend fun count(): Int

    @Query("DELETE FROM mood_entries")
    suspend fun clearAll()
}