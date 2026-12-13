package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.dao.MedicationLogDao
import com.example.data.local.entity.MedicationLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@Database(entities = [MedicationLog::class], version = 5, exportSchema = false)
abstract class MedicationLogMigrationTestDatabase : RoomDatabase() {
    abstract fun medicationLogDao(): MedicationLogDao
}

@RunWith(AndroidJUnit4::class)
class MedicationLogMigrationTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private var database: MedicationLogMigrationTestDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(TEST_DATABASE_NAME)
    }

    @Test
    fun migrationKeepsMostCompleteDuplicateBeforeAddingUniqueIndex() = runBlocking {
        createVersion4DatabaseWithDuplicates()

        database = Room.databaseBuilder(
            context,
            MedicationLogMigrationTestDatabase::class.java,
            TEST_DATABASE_NAME
        )
            .addMigrations(AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        val logs = database!!.medicationLogDao().getLogsForDate(TEST_DATE).first()
        val retained = logs.single()

        assertEquals(3L, retained.id)
        assertTrue(retained.taken)
        assertEquals(2_000L, retained.takenAt)
        assertEquals(-1L, database!!.medicationLogDao().insertLog(retained.copy(id = 0)))
    }

    private fun createVersion4DatabaseWithDuplicates() {
        context.deleteDatabase(TEST_DATABASE_NAME)
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(TEST_DATABASE_NAME)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS medication_logs (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            medicationId INTEGER NOT NULL,
                            medicationName TEXT NOT NULL,
                            scheduledDate TEXT NOT NULL,
                            scheduledTime TEXT NOT NULL,
                            taken INTEGER NOT NULL,
                            takenAt INTEGER,
                            memo TEXT
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(configuration)
        val db = helper.writableDatabase
        db.execSQL(INSERT_LOG_SQL, arrayOf(1L, 0, null))
        db.execSQL(INSERT_LOG_SQL, arrayOf(2L, 1, 1_000L))
        db.execSQL(INSERT_LOG_SQL, arrayOf(3L, 1, 2_000L))
        helper.close()
    }

    private companion object {
        const val TEST_DATABASE_NAME = "medication-log-migration-test"
        const val TEST_DATE = "2026-09-13"
        const val INSERT_LOG_SQL = """
            INSERT INTO medication_logs (
                id, medicationId, medicationName, scheduledDate, scheduledTime, taken, takenAt, memo
            ) VALUES (?, 7, '테스트 약', '2026-09-13', '08:00', ?, ?, NULL)
        """
    }
}
