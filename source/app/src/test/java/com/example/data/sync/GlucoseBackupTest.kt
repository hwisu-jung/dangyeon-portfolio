package com.example.data.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GlucoseRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GlucoseBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private val store = RoomGlucoseSyncLocal(db)
    private val remote = FakeRemote()
    private var allowed = true
    private val engine = GlucoseSyncEngine(store, remote) { check(allowed) }
    @After fun close() { db.close() }
    private fun row(value: Int = 100) = GlucoseRecord(date = "2026-09-23", time = "08:00", glucoseValue = value, mealPhotoBase64 = "private photo")
    private fun io(block: suspend () -> Unit) = runBlocking { withContext(Dispatchers.IO) { block() } }

    @Test fun stableIdentityAndCrud() = io {
        val id = db.glucoseDao().insertRecord(row())
        val stable = store.snapshot().single().entry.remoteId
        assertEquals(stable, store.snapshot().single().entry.remoteId)
        engine.sync(); engine.sync()
        assertEquals(1, remote.rows.size); assertEquals(1L, remote.rows[stable]!!.revision)
        assertFalse(remote.rows[stable]!!.json!!.contains("private photo"))
        db.glucoseDao().updateRecord(row(120).copy(id = id)); engine.sync()
        assertEquals(2L, remote.rows[stable]!!.revision)
        db.glucoseDao().deleteRecord(id); engine.sync(); engine.sync()
        assertNull(remote.rows[stable]!!.json); assertEquals(3L, remote.rows[stable]!!.revision)
    }

    @Test fun restoreUsesNewLocalId() = io {
        db.glucoseDao().insertRecord(row(99).copy(id = 50))
        val cloudId = CloudRecordContract.newRecordId()
        remote.rows[cloudId] = RemoteGlucose(cloudId, 3, GlucoseWire.encode(row(123)))
        engine.sync(); engine.sync()
        val rows = db.glucoseDao().getAllRecords().first()
        assertEquals(2, rows.size)
        val restored = rows.single { it.glucoseValue == 123 }
        assertNotEquals(50L, restored.id); assertNull(restored.mealPhotoBase64)
        assertEquals(3L, store.snapshot().single { it.entry.remoteId == cloudId }.entry.remoteRevision)
    }

    @Test fun offlineAndLostAcknowledgement() = io {
        db.glucoseDao().insertRecord(row())
        remote.failBeforeWrite = true
        try { engine.sync(); fail() } catch (_: java.io.IOException) { }
        val stable = store.snapshot().single().entry.remoteId
        assertEquals(0, remote.rows.size)
        remote.failBeforeWrite = false; remote.loseAcknowledgement = true
        try { engine.sync(); fail() } catch (_: java.io.IOException) { }
        assertEquals(0L, store.snapshot().single().entry.remoteRevision)
        remote.loseAcknowledgement = false; engine.sync()
        assertEquals(setOf(stable), remote.rows.keys)
        assertEquals(1L, store.snapshot().single().entry.remoteRevision)
    }

    @Test fun conflictingEditsNeedChoice() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync()
        val key = store.snapshot().single().entry.remoteId
        db.glucoseDao().updateRecord(row(110).copy(id = id))
        remote.rows[key] = RemoteGlucose(key, 2, GlucoseWire.encode(row(120)))
        val conflict = engine.sync().conflicts.single()
        assertEquals(110, db.glucoseDao().getRecordById(id)!!.glucoseValue)
        assertEquals(2L, remote.rows[key]!!.revision)
        engine.resolve(conflict, true); engine.sync()
        assertEquals(110, GlucoseWire.decode(remote.rows[key]!!.json!!).glucoseValue)
        assertEquals(3L, remote.rows[key]!!.revision)
        assertEquals("private photo", db.glucoseDao().getRecordById(id)!!.mealPhotoBase64)
    }

    @Test fun remoteChoiceAndConcurrentLocalEdit() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync()
        val key = store.snapshot().single().entry.remoteId
        remote.rows[key] = RemoteGlucose(key, 2, GlucoseWire.encode(row(120)))
        remote.afterList = { db.glucoseDao().updateRecord(row(130).copy(id = id)) }
        assertTrue(engine.sync().changedWhileSyncing)
        assertEquals(130, db.glucoseDao().getRecordById(id)!!.glucoseValue)
        remote.afterList = {}
        val conflict = engine.sync().conflicts.single()
        engine.resolve(conflict, false); engine.sync()
        assertEquals(120, db.glucoseDao().getRecordById(id)!!.glucoseValue)
        assertEquals("private photo", db.glucoseDao().getRecordById(id)!!.mealPhotoBase64)
    }

    @Test fun deletedCloudRecordIsNotResurrected() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync()
        val key = store.snapshot().single().entry.remoteId
        db.glucoseDao().updateRecord(row(150).copy(id = id))
        remote.rows[key] = RemoteGlucose(key, 2, null)
        val conflict = engine.sync().conflicts.single()
        engine.resolve(conflict, true); engine.sync()
        assertNull(remote.rows[key]!!.json)
        assertEquals(2, remote.rows.size)
        assertNotEquals(key, store.snapshot().single().entry.remoteId)
    }

    @Test fun remoteDeletionRemovesUneditedRow() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync()
        val key = store.snapshot().single().entry.remoteId
        remote.rows[key] = RemoteGlucose(key, 2, null)
        assertTrue(engine.sync().conflicts.isEmpty())
        assertNull(db.glucoseDao().getRecordById(id))
        assertTrue(engine.sync().conflicts.isEmpty())
    }

    @Test fun purgeChoiceDoesNotRepeatConflict() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync(); remote.rows.clear()
        val conflict = engine.sync().conflicts.single()
        engine.resolve(conflict, false)
        assertTrue(engine.sync().conflicts.isEmpty())
        assertNull(db.glucoseDao().getRecordById(id)); assertTrue(remote.rows.isEmpty())
    }

    @Test fun staleChoiceCannotOverwriteNewerEdit() = io {
        val id = db.glucoseDao().insertRecord(row()); engine.sync()
        val key = store.snapshot().single().entry.remoteId
        db.glucoseDao().updateRecord(row(110).copy(id = id))
        remote.rows[key] = RemoteGlucose(key, 2, GlucoseWire.encode(row(120)))
        val conflict = engine.sync().conflicts.single()
        db.glucoseDao().updateRecord(row(130).copy(id = id))
        try { engine.resolve(conflict, false); fail() } catch (_: IllegalStateException) { }
        assertEquals(130, db.glucoseDao().getRecordById(id)!!.glucoseValue)
    }

    @Test fun accountSwitchStopsSync() = io {
        db.glucoseDao().insertRecord(row())
        remote.afterList = { allowed = false }
        try { engine.sync(); fail() } catch (_: IllegalStateException) { }
        assertTrue(remote.rows.isEmpty()); assertEquals(1, db.glucoseDao().getAllRecords().first().size)
    }

    @Test fun invalidDateStaysOnDevice() = io {
        db.glucoseDao().insertRecord(row().copy(date = "2026-02-31"))
        try { engine.sync(); fail() } catch (_: java.time.DateTimeException) { }
        assertTrue(remote.rows.isEmpty()); assertEquals(1, db.glucoseDao().getAllRecords().first().size)
    }

    @Test fun optInAndRolloutGate() = io {
        val manager = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        db.glucoseDao().insertRecord(row())
        manager.sync()
        assertFalse(manager.state.value.enabled); assertTrue(remote.rows.isEmpty())
        remote.ready = false
        try { manager.enable(); fail() } catch (_: IllegalStateException) { }
        assertFalse(manager.state.value.enabled); assertEquals(0, remote.preferenceWrites)
        remote.ready = true; manager.enable()
        assertTrue(manager.state.value.enabled); assertEquals(1, remote.rows.size)
        assertTrue(manager.state.value.lastSuccess > 0)
    }

    @Test fun offlineDisableIsDurable() = io {
        val manager = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        manager.enable(); remote.failPreference = true
        manager.disable()
        assertFalse(manager.state.value.enabled)
        assertTrue(GlucoseBackupManager.preferences(context, "A").getBoolean("pending_disable", false))
        try { manager.sync(); fail() } catch (_: java.io.IOException) { }
        db.glucoseDao().insertRecord(row())
        remote.failPreference = false; manager.sync()
        assertFalse(remote.enabled); assertTrue(remote.rows.isEmpty())
        assertFalse(GlucoseBackupManager.preferences(context, "A").getBoolean("pending_disable", false))
        assertFalse(manager.state.value.running)
        assertTrue(manager.state.value.message.contains("백업이 꺼져"))
        val recreated = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        assertEquals(manager.state.value.message, recreated.state.value.message)
    }

    @Test fun anotherDeviceCanStopBackup() = io {
        val manager = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        manager.enable(); remote.enabled = false
        db.glucoseDao().insertRecord(row()); manager.sync()
        assertFalse(manager.state.value.enabled); assertTrue(remote.rows.isEmpty())
    }

    @Test fun resetRequiresBackupOff() = io {
        val manager = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        db.glucoseDao().insertRecord(row()); manager.enable()
        try { manager.clearDeviceData(); fail() } catch (_: IllegalStateException) { }
        assertEquals(1, db.glucoseDao().getAllRecords().first().size)
        manager.disable(); manager.clearDeviceData()
        assertEquals(0, db.glucoseDao().getAllRecords().first().size)
        assertEquals(1, remote.rows.size)
    }

    @Test fun incrementalSyncSkipsUnchangedCloudRowsButFindsRemoteDeletion() = io {
        val id = db.glucoseDao().insertRecord(row())
        engine.sync()
        val key = store.snapshot().single().entry.remoteId
        val first = engine.sync().checkpointMillis!!
        assertTrue(engine.sync(first).conflicts.isEmpty())
        assertEquals(1, remote.lastListedCount)
        remote.rows[key] = RemoteGlucose(key, 2, null)
        assertTrue(engine.sync(first).conflicts.isEmpty())
        assertNull(db.glucoseDao().getRecordById(id))
    }

    @Test fun incrementalSyncChecksDirtyRowsAndRecreatesConflict() = io {
        val id = db.glucoseDao().insertRecord(row())
        engine.sync()
        val key = store.snapshot().single().entry.remoteId
        val cursor = engine.sync().checkpointMillis!!
        val secondKey = CloudRecordContract.newRecordId()
        remote.rows[secondKey] = RemoteGlucose(secondKey, 1, GlucoseWire.encode(row(90)))
        val laterCursor = engine.sync(cursor).checkpointMillis!!
        db.glucoseDao().updateRecord(row(110).copy(id = id))
        // The server record predates the cursor, so it is absent from the delta.
        val result = engine.sync(laterCursor)
        assertEquals(1, remote.lastListedCount)
        assertEquals(110, GlucoseWire.decode(remote.rows[key]!!.json!!).glucoseValue)
        assertTrue(result.conflicts.isEmpty())
        db.glucoseDao().updateRecord(row(115).copy(id = id))
        remote.rows[key] = RemoteGlucose(key, 3, GlucoseWire.encode(row(120)))
        val conflict = engine.sync(laterCursor).conflicts.single()
        assertEquals(3L, conflict.remote!!.revision)
        // A later checkpoint must still rediscover the unresolved local edit.
        remote.rows[secondKey] = RemoteGlucose(secondKey, 2, GlucoseWire.encode(row(95)))
        val newestCursor = engine.sync(laterCursor).checkpointMillis
        assertEquals(key, engine.sync(newestCursor).conflicts.single().local.entry.remoteId)
    }

    @Test fun clearingDeviceDataResetsRemoteCursorForRestore() = io {
        val manager = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {})
        db.glucoseDao().insertRecord(row())
        manager.enable(); manager.sync()
        assertTrue(GlucoseBackupManager.preferences(context, "A").contains("remote_checkpoint_ms"))
        manager.disable(); manager.clearDeviceData()
        assertFalse(GlucoseBackupManager.preferences(context, "A").contains("remote_checkpoint_ms"))
        manager.enable()
        assertEquals(1, db.glucoseDao().getAllRecords().first().size)
    }

    @Test fun quotaPausePreservesRecordsCursorAndResumesAfterRecreation() = io {
        var clock = 1000L
        fun manager() = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {}, { clock })
        val first = manager()
        first.enable()
        val prefs = GlucoseBackupManager.preferences(context, "A")
        val checkpoint = prefs.getLong("remote_checkpoint_ms", -1)
        db.glucoseDao().insertRecord(row())
        remote.quotaOnWrite = true
        try { first.sync(); fail() } catch (_: com.google.firebase.firestore.FirebaseFirestoreException) { }
        assertEquals(BackupQuotaPolicy.MESSAGE, first.state.value.message)
        assertEquals(checkpoint, prefs.getLong("remote_checkpoint_ms", -1))
        assertEquals(1, db.glucoseDao().getAllRecords().first().size)
        assertEquals(0L, store.snapshot().single().entry.remoteRevision)
        val reads = remote.availableCalls
        val restarted = manager()
        repeat(3) { restarted.sync(); restarted.enable() }
        assertEquals(reads, remote.availableCalls)
        remote.quotaOnWrite = false
        clock += BackupQuotaPolicy.COOLDOWN_MS
        restarted.sync()
        assertEquals(1, remote.rows.size)
        assertEquals(1L, store.snapshot().single().entry.remoteRevision)
        assertFalse(prefs.contains(BackupQuotaPolicy.RETRY_AFTER))
    }

    @Test fun quotaPauseKeepsPendingDisableAndOtherAccountsIndependent() = io {
        var clock = 1000L
        val a = GlucoseBackupManager(context, "A", { allowed }, db, remote, {}, {}, { clock })
        a.enable()
        db.glucoseDao().insertRecord(row())
        remote.quotaOnWrite = true
        try { a.sync(); fail() } catch (_: com.google.firebase.firestore.FirebaseFirestoreException) { }
        a.disable()
        val writes = remote.preferenceWrites
        a.sync()
        assertEquals(writes, remote.preferenceWrites)
        assertTrue(GlucoseBackupManager.preferences(context, "A").getBoolean("pending_disable", false))
        assertEquals(0, GlucoseBackupManager.preferences(context, "B").getLong(BackupQuotaPolicy.RETRY_AFTER, 0).toInt())
        clock += BackupQuotaPolicy.COOLDOWN_MS
        a.sync()
        assertFalse(remote.enabled)
        assertFalse(GlucoseBackupManager.preferences(context, "A").getBoolean("pending_disable", false))
        assertEquals(1, db.glucoseDao().getAllRecords().first().size)
    }

    @Test fun quotaClassificationDoesNotTreatOfflineOrPermissionErrorsAsQuota() {
        val quota = com.google.firebase.firestore.FirebaseFirestoreException("quota", com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED)
        assertTrue(BackupQuotaPolicy.isQuotaError(RuntimeException(quota)))
        assertFalse(BackupQuotaPolicy.isQuotaError(java.io.IOException("offline")))
        assertFalse(BackupQuotaPolicy.isQuotaError(com.google.firebase.firestore.FirebaseFirestoreException("denied", com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)))
    }

    private class FakeRemote : GlucoseSyncRemote {
        val rows = mutableMapOf<String, RemoteGlucose>()
        private val seen = mutableMapOf<String, RemoteGlucose>()
        private val updated = mutableMapOf<String, Long>()
        private var clock = 0L
        var lastListedCount = 0
        var failBeforeWrite = false
        var loseAcknowledgement = false
        var quotaOnWrite = false
        var availableCalls = 0
        var ready = true
        var enabled = true
        var failPreference = false
        var preferenceWrites = 0
        var afterList: suspend () -> Unit = {}
        override suspend fun available(): Boolean { availableCalls++; return ready }
        override suspend fun setEnabled(enabled: Boolean) {
            if (failPreference) throw java.io.IOException("offline")
            preferenceWrites++; this.enabled = enabled
        }
        override suspend fun isEnabled() = enabled
        override suspend fun list(sinceMillis: Long?): RemoteGlucoseBatch {
            for ((id, row) in rows) if (seen[id] != row) {
                seen[id] = row
                updated[id] = ++clock
            }
            val result = rows.values.filter { sinceMillis == null || updated.getValue(it.id) >= sinceMillis }
            lastListedCount = result.size
            val checkpoint = result.maxOfOrNull { updated.getValue(it.id) } ?: sinceMillis
            afterList()
            return RemoteGlucoseBatch(result, checkpoint)
        }
        override suspend fun get(id: String) = rows[id]
        override suspend fun write(id: String, expectedRevision: Long, json: String?): RemoteGlucose {
            if (quotaOnWrite) throw com.google.firebase.firestore.FirebaseFirestoreException("quota", com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED)
            if (failBeforeWrite) throw java.io.IOException("offline")
            check((rows[id]?.revision ?: 0) == expectedRevision)
            val saved = RemoteGlucose(id, expectedRevision + 1, json); rows[id] = saved
            if (loseAcknowledgement) throw java.io.IOException("response lost")
            return saved
        }
    }
}
