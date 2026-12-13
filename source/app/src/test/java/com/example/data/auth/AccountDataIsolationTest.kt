package com.example.data.auth

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.HealthDailySummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccountDataIsolationTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun accountSwitch() = runBlocking {
        withContext(Dispatchers.IO) {
            val accountA = "a-${UUID.randomUUID()}"
            val accountB = "b-${UUID.randomUUID()}"
            val a = AppDatabase.getDatabase(context, accountA)
            val b = AppDatabase.getDatabase(context, accountB)
            val signedOut = AppDatabase.getDatabase(context, null)
            a.glucoseDao().insertRecord(GlucoseRecord(id = 1, glucoseValue = 101))
            a.healthDailySummaryDao().upsert(HealthDailySummary(date = "2026-09-22", steps = 1234))
            assertTrue(b.glucoseDao().getAllRecords().first().isEmpty())
            assertTrue(signedOut.glucoseDao().getAllRecords().first().isEmpty())
            assertNull(b.healthDailySummaryDao().observeByDate("2026-09-22").first())

            b.glucoseDao().insertRecord(GlucoseRecord(id = 1, glucoseValue = 202))
            b.glucoseDao().deleteRecord(1)
            assertEquals(101, a.glucoseDao().getRecordById(1)?.glucoseValue)

            // A task captured before logout continues to use A, never B.
            a.glucoseDao().insertRecord(GlucoseRecord(id = 2, glucoseValue = 111))
            assertTrue(b.glucoseDao().getAllRecords().first().isEmpty())
            val returnedA = AppDatabase.getDatabase(context, accountA)
            assertEquals(listOf(101, 111), returnedA.glucoseDao().getAllRecords().first().sortedBy { it.id }.map { it.glucoseValue })
            assertEquals(1234L, returnedA.healthDailySummaryDao().observeByDate("2026-09-22").first()?.steps)
        }
    }

    @Test
    fun onboardingAndConsentRemainWithTheirAccount() = runBlocking {
        val uid = "settings-${UUID.randomUUID()}"
        val consent = booleanPreferencesKey("medical_safety_accepted")
        val onboarding = booleanPreferencesKey("onboarding_completed")
        val a = AccountStorage.settings(context, uid)
        a.edit { it[consent] = true; it[onboarding] = true }
        val b = AccountStorage.settings(context, "$uid-b")
        assertNull(b.data.first()[consent])
        assertNull(b.data.first()[onboarding])
        assertNull(AccountStorage.settings(context, null).data.first()[consent])
        assertEquals(true, AccountStorage.settings(context, uid).data.first()[consent])
    }

    @Test
    fun profileSettingsDoNotCrossAccountsOrLoggedOutState() {
        val uid = "profile-${UUID.randomUUID()}"
        AccountStorage.profile(context, uid).edit().putString("google_name", "Account A").commit()
        assertFalse(AccountStorage.profile(context, "$uid-b").contains("google_name"))
        assertFalse(AccountStorage.profile(context, null).contains("google_name"))
        assertEquals("Account A", AccountStorage.profile(context, uid).getString("google_name", null))
    }

    @Test
    fun preserveLegacy() = runBlocking {
        withContext(Dispatchers.IO) {
            val legacy = context.getDatabasePath("yaksok_dm_database_v2")
            legacy.parentFile!!.mkdirs()
            val original = byteArrayOf(8, 7, 6, 5)
            legacy.writeBytes(original)
            val legacyPrefs = context.getSharedPreferences("profile_prefs", 0)
            legacyPrefs.edit().putString("google_name", "Unattributed legacy owner").commit()

            val uid = "new-${UUID.randomUUID()}"
            val fresh = AppDatabase.getDatabase(context, uid)
            assertTrue(fresh.glucoseDao().getAllRecords().first().isEmpty())
            assertFalse(AccountStorage.profile(context, uid).contains("google_name"))
            assertArrayEquals(original, legacy.readBytes())
            assertTrue(legacyPrefs.contains("google_name"))
            assertTrue(AccountStorage.hasLegacyRecords(context))
        }
    }

    @Test
    fun staleOrUnattributedReminderCannotActOnAnotherAccount() {
        assertTrue(AccountStorage.ownsSession("A", "A"))
        assertFalse(AccountStorage.ownsSession("A", "B"))
        assertFalse(AccountStorage.ownsSession("A", null))
        assertFalse(AccountStorage.ownsSession(null, "B"))
        assertFalse(AccountStorage.ownsSession(null, null))
    }
}
