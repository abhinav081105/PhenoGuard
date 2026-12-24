package com.phenoguard.app.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.phenoguard.app.data.local.dao.AlertDao
import com.phenoguard.app.data.local.dao.MoodDao
import com.phenoguard.app.data.local.dao.PostureDao
import com.phenoguard.app.data.local.dao.SharedReportDao
import com.phenoguard.app.data.local.dao.UsageMetricsDao
import com.phenoguard.app.data.local.entity.AlertEntity
import com.phenoguard.app.data.local.entity.MoodEntryEntity
import com.phenoguard.app.data.local.entity.PostureSampleEntity
import com.phenoguard.app.data.local.entity.SharedReportEntity
import com.phenoguard.app.data.local.entity.UsageRecordEntity

@Database(
    entities = [UsageRecordEntity::class, SharedReportEntity::class, MoodEntryEntity::class, AlertEntity::class, PostureSampleEntity::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun usageMetricsDao(): UsageMetricsDao

    abstract fun sharedReportDao(): SharedReportDao

    abstract fun moodDao(): MoodDao

    abstract fun alertDao(): AlertDao

    abstract fun postureDao(): PostureDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "phenoguard_secure.db"
                ).fallbackToDestructiveMigration()
                 .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
