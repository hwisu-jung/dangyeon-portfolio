package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.*
import com.example.data.local.entity.*

@Database(
    entities = [
        Medication::class,
        MedicationLog::class,
        GlucoseRecord::class,
        LifestyleRecord::class,
        ReportInsight::class,
        HealthDailySummary::class,
        GlucoseSyncEntry::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun medicationLogDao(): MedicationLogDao
    abstract fun glucoseDao(): GlucoseDao
    abstract fun lifestyleDao(): LifestyleDao
    abstract fun reportInsightDao(): ReportInsightDao
    abstract fun healthDailySummaryDao(): HealthDailySummaryDao
    abstract fun glucoseSyncDao(): GlucoseSyncDao

    companion object {
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS glucose_sync_entries (localId INTEGER NOT NULL PRIMARY KEY, remoteId TEXT NOT NULL, baseJson TEXT, remoteRevision INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_glucose_sync_entries_remoteId ON glucose_sync_entries (remoteId)")
            }
        }
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM medication_logs
                    WHERE id IN (
                        SELECT duplicate.id
                        FROM medication_logs AS duplicate
                        JOIN medication_logs AS preferred
                          ON preferred.medicationId = duplicate.medicationId
                         AND preferred.scheduledDate = duplicate.scheduledDate
                         AND preferred.scheduledTime = duplicate.scheduledTime
                        WHERE preferred.taken > duplicate.taken
                           OR (
                               preferred.taken = duplicate.taken
                               AND COALESCE(preferred.takenAt, -1) > COALESCE(duplicate.takenAt, -1)
                           )
                           OR (
                               preferred.taken = duplicate.taken
                               AND COALESCE(preferred.takenAt, -1) = COALESCE(duplicate.takenAt, -1)
                               AND preferred.id > duplicate.id
                           )
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS
                    index_medication_logs_medicationId_scheduledDate_scheduledTime
                    ON medication_logs (medicationId, scheduledDate, scheduledTime)
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS health_daily_summaries (
                        date TEXT NOT NULL PRIMARY KEY,
                        exerciseMinutes INTEGER,
                        exerciseSessionCount INTEGER NOT NULL,
                        sleepMinutes INTEGER,
                        steps INTEGER,
                        caloriesKcal REAL,
                        distanceMeters REAL,
                        averageHeartRate INTEGER,
                        minHeartRate INTEGER,
                        maxHeartRate INTEGER,
                        importedAt INTEGER NOT NULL,
                        sourcePackage TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val instances = mutableMapOf<String, AppDatabase>()

        fun getDatabase(context: Context): AppDatabase = getDatabase(
            context, com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        )

        @Synchronized
        fun getDatabase(context: Context, ownerUid: String?): AppDatabase {
            val name = com.example.data.auth.AccountStorage.databaseName(ownerUid)
            val cacheKey = context.getDatabasePath(name).absolutePath
            return instances.getOrPut(cacheKey) {
                Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    // Never erase health records when an upgrade path is missing.
                    .build()
            }
        }
    }
}
