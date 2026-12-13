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
import com.example.data.local.dao.HealthDailySummaryDao
import com.example.data.local.entity.HealthDailySummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@Database(entities = [HealthDailySummary::class], version = 6, exportSchema = false)
abstract class HealthDailySummaryMigrationTestDatabase : RoomDatabase() {
    abstract fun healthDailySummaryDao(): HealthDailySummaryDao
}

@RunWith(AndroidJUnit4::class)
class HealthDailySummaryMigrationTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private var database: HealthDailySummaryMigrationTestDatabase? = null

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase(TEST_DATABASE_NAME)
    }

    @Test
    fun migrationCreatesDailySummaryTable() = runBlocking {
        createVersion5Database()

        database = Room.databaseBuilder(
            context,
            HealthDailySummaryMigrationTestDatabase::class.java,
            TEST_DATABASE_NAME
        )
            .addMigrations(AppDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        assertNull(database!!.healthDailySummaryDao().observeByDate("2026-09-16").first())

        val summary = HealthDailySummary(date = "2026-09-16", steps = 8_421)
        database!!.healthDailySummaryDao().upsert(summary)
        assertEquals(summary, database!!.healthDailySummaryDao().observeByDate(summary.date).first())
    }

    private fun createVersion5Database() {
        context.deleteDatabase(TEST_DATABASE_NAME)
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(TEST_DATABASE_NAME)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(configuration).apply {
            writableDatabase
            close()
        }
    }

    private companion object {
        const val TEST_DATABASE_NAME = "health-daily-summary-migration-test"
    }
}
