package com.example.data.sync

import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GlucoseSyncEntry
import kotlinx.coroutines.flow.first

class RoomGlucoseSyncLocal(private val db: AppDatabase) : GlucoseSyncLocal {
    override suspend fun snapshot(): List<LocalGlucose> = db.withTransaction {
        val rows = db.glucoseDao().getAllRecords().first().associateBy { it.id }
        val mappings = db.glucoseSyncDao().all().associateBy { it.localId }
        rows.keys.filter { it !in mappings }.forEach {
            db.glucoseSyncDao().insert(GlucoseSyncEntry(it, CloudRecordContract.newRecordId()))
        }
        db.glucoseSyncDao().all().map { LocalGlucose(it, rows[it.localId]?.let(GlucoseWire::encode)) }
    }

    override suspend fun restore(remote: RemoteGlucose) = db.withTransaction {
        if (remote.json != null && db.glucoseSyncDao().all().none { it.remoteId == remote.id }) {
            GlucoseWire.validate(remote.json)
            val id = db.glucoseDao().insertRecord(GlucoseWire.decode(remote.json).copy(createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
            db.glucoseSyncDao().insert(GlucoseSyncEntry(id, remote.id, remote.json, remote.revision))
        }
        Unit
    }

    override suspend fun acknowledge(local: LocalGlucose, remote: RemoteGlucose) = db.withTransaction {
        val latest = db.glucoseSyncDao().find(local.entry.localId)
        if (latest == local.entry) db.glucoseSyncDao().update(latest.copy(baseJson = remote.json, remoteRevision = remote.revision))
        Unit
    }

    override suspend fun applyRemote(local: LocalGlucose, remote: RemoteGlucose?): Boolean = db.withTransaction {
        if (!unchanged(local)) return@withTransaction false
        val row = db.glucoseDao().getRecordById(local.entry.localId)
        val payload = remote?.json
        if (payload == null) db.glucoseDao().deleteRecord(local.entry.localId)
        else {
            GlucoseWire.validate(payload)
            db.glucoseDao().insertRecord(GlucoseWire.decode(payload).copy(id = local.entry.localId,
                mealPhotoBase64 = row?.mealPhotoBase64, createdAt = row?.createdAt ?: System.currentTimeMillis(), updatedAt = System.currentTimeMillis()))
        }
        db.glucoseSyncDao().update(local.entry.copy(baseJson = payload, remoteRevision = remote?.revision ?: 0))
        true
    }

    override suspend fun keepLocal(conflict: GlucoseConflict): Boolean = db.withTransaction {
        val local = conflict.local
        if (!unchanged(local)) return@withTransaction false
        // An explicit choice can save a new copy of a deleted record, never revive its old ID.
        val entry = if (conflict.remote?.json == null && local.json != null)
            GlucoseSyncEntry(local.entry.localId, CloudRecordContract.newRecordId())
        else local.entry.copy(baseJson = conflict.remote?.json, remoteRevision = conflict.remote?.revision ?: 0)
        db.glucoseSyncDao().update(entry)
        true
    }

    private suspend fun unchanged(local: LocalGlucose) = db.glucoseSyncDao().find(local.entry.localId) == local.entry &&
        db.glucoseDao().getRecordById(local.entry.localId)?.let(GlucoseWire::encode) == local.json
}
