package com.example.data.local

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.local.entity.MedicationLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MedicationLogUniquenessTest {
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun duplicateScheduleInsertIsIgnoredAndExistingTakenStateIsPreserved() = runBlocking {
        val log = scheduledLog(taken = true)
        val firstId = database.medicationLogDao().insertLog(log)
        val duplicateId = database.medicationLogDao().insertLog(log.copy(taken = false, takenAt = null))

        val stored = database.medicationLogDao().getLogsForDate(TEST_DATE).first()

        assertTrue(firstId > 0)
        assertEquals(-1L, duplicateId)
        assertEquals(1, stored.size)
        assertTrue(stored.single().taken)
    }

    @Test
    fun concurrentDuplicateInsertsCreateExactlyOneLog() = runBlocking {
        val insertResults = List(4) {
            async(Dispatchers.IO) {
                database.medicationLogDao().insertLog(scheduledLog())
            }
        }.awaitAll()

        val stored = database.medicationLogDao().getLogsForDate(TEST_DATE).first()

        assertEquals(1, insertResults.count { it > 0 })
        assertEquals(3, insertResults.count { it == -1L })
        assertEquals(1, stored.size)
    }

    private fun scheduledLog(taken: Boolean = false) = MedicationLog(
        medicationId = 7L,
        medicationName = "테스트 약",
        scheduledDate = TEST_DATE,
        scheduledTime = "08:00",
        taken = taken,
        takenAt = if (taken) 1_700_000_000_000L else null
    )

    private companion object {
        const val TEST_DATE = "2026-09-13"
    }
}
