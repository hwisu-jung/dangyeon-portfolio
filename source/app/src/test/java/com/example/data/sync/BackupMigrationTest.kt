package com.example.data.sync

import android.app.Application
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.dao.GlucoseDao
import com.example.data.local.entity.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@Database(entities = [Medication::class, MedicationLog::class, GlucoseRecord::class, LifestyleRecord::class,
    ReportInsight::class, HealthDailySummary::class], version = 6, exportSchema = false)
abstract class BackupLegacyDb : RoomDatabase() { abstract fun glucoseDao(): GlucoseDao }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupMigrationTest {
    @Test fun preserve() = runBlocking { withContext(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val name = "migration-${UUID.randomUUID()}"
        val old = Room.databaseBuilder(context, BackupLegacyDb::class.java, name).build()
        old.glucoseDao().insertRecord(GlucoseRecord(id = 3, date = "2026-09-23", time = "08:00", glucoseValue = 123, mealPhotoBase64 = "photo"))
        old.close()
        val current = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(AppDatabase.MIGRATION_6_7).build()
        try {
            assertEquals(123, current.glucoseDao().getRecordById(3)!!.glucoseValue)
            assertEquals("photo", current.glucoseDao().getRecordById(3)!!.mealPhotoBase64)
            assertEquals(0, current.glucoseSyncDao().all().size)
            assertEquals(1, RoomGlucoseSyncLocal(current).snapshot().size)
        } finally { current.close() }
    } }
}
