package com.example.data.sync

import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.GlucoseSyncEntry
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime

object GlucoseWire {
    private val json = Json { encodeDefaults = true }
    fun encode(record: GlucoseRecord) = json.encodeToString(record.copy(id = 0, mealPhotoBase64 = null, createdAt = 0, updatedAt = 0))
    fun decode(value: String): GlucoseRecord = json.decodeFromString(value)
    fun validate(value: String) {
        val r = decode(value)
        LocalDate.parse(r.date); LocalTime.parse(r.time)
        require(r.time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")))
        require(r.glucoseValue in 1..2000 && r.measurementType.length <= 80 && r.mealType.length <= 80)
        require(r.mealMemo.length <= 4000 && r.memo.length <= 4000)
    }
}

data class LocalGlucose(val entry: GlucoseSyncEntry, val json: String?)
data class RemoteGlucose(val id: String, val revision: Long, val json: String?)
data class RemoteGlucoseBatch(val records: List<RemoteGlucose>, val checkpointMillis: Long?)
data class GlucoseConflict(val local: LocalGlucose, val remote: RemoteGlucose?)
data class GlucoseSyncResult(val conflicts: List<GlucoseConflict>, val changedWhileSyncing: Boolean, val checkpointMillis: Long?)

interface GlucoseSyncLocal {
    suspend fun snapshot(): List<LocalGlucose>
    suspend fun restore(remote: RemoteGlucose)
    suspend fun acknowledge(local: LocalGlucose, remote: RemoteGlucose)
    suspend fun applyRemote(local: LocalGlucose, remote: RemoteGlucose?): Boolean
    suspend fun keepLocal(conflict: GlucoseConflict): Boolean
}

interface GlucoseSyncRemote {
    suspend fun available(): Boolean
    suspend fun setEnabled(enabled: Boolean)
    suspend fun isEnabled(): Boolean
    /** Null performs the initial full scan; later scans include the checkpoint timestamp. */
    suspend fun list(sinceMillis: Long?): RemoteGlucoseBatch
    suspend fun get(id: String): RemoteGlucose?
    /** Must compare-and-set in a server transaction; never queue offline writes. */
    suspend fun write(id: String, expectedRevision: Long, json: String?): RemoteGlucose
}

class GlucoseSyncEngine(
    private val local: GlucoseSyncLocal,
    private val remote: GlucoseSyncRemote,
    private val ensureAllowed: () -> Unit
) {
    suspend fun sync(sinceMillis: Long? = null): GlucoseSyncResult {
        ensureAllowed()
        val locals = local.snapshot()
        val batch = remote.list(sinceMillis)
        val remotes = batch.records.associateBy { it.id }
        ensureAllowed()
        val known = locals.map { it.entry.remoteId }.toSet()
        for (r in remotes.values.filter { it.id !in known && it.json != null }) {
            ensureAllowed(); local.restore(r)
        }
        val conflicts = mutableListOf<GlucoseConflict>()
        var changed = false
        for (l in locals) {
            ensureAllowed()
            // A dirty local row must check the server even when it was absent from the delta.
            // This also recreates conflicts after a process restart.
            val r = remotes[l.entry.remoteId] ?: if (sinceMillis != null && l.entry.remoteRevision > 0 &&
                l.json != l.entry.baseJson) remote.get(l.entry.remoteId) else null
            when {
                sinceMillis != null && r == null && l.entry.remoteRevision > 0 && l.json == l.entry.baseJson -> Unit
                r != null && l.json == r.json -> local.acknowledge(l, r)
                r != null && l.entry.remoteRevision > 0 && l.json == l.entry.baseJson -> {
                    changed = !local.applyRemote(l, r) || changed
                }
                r == null && l.entry.remoteRevision == 0L && l.json == null -> Unit
                (r == null && l.entry.remoteRevision == 0L) ||
                    (r != null && r.json != null && r.revision == l.entry.remoteRevision) -> {
                    l.json?.let(GlucoseWire::validate)
                    val saved = remote.write(l.entry.remoteId, l.entry.remoteRevision, l.json)
                    ensureAllowed(); local.acknowledge(l, saved)
                }
                else -> conflicts += GlucoseConflict(l, r)
            }
        }
        val finalLocals = local.snapshot()
        changed = changed || finalLocals.any { it.json != it.entry.baseJson && conflicts.none { c -> c.local.entry.remoteId == it.entry.remoteId } }
        return GlucoseSyncResult(conflicts, changed, batch.checkpointMillis)
    }

    suspend fun resolve(conflict: GlucoseConflict, useDevice: Boolean) {
        ensureAllowed()
        check(remote.get(conflict.local.entry.remoteId) == conflict.remote) { "서버 기록이 다시 변경됐습니다. 동기화 후 다시 선택해주세요." }
        ensureAllowed()
        val applied = if (useDevice) local.keepLocal(conflict) else local.applyRemote(conflict.local, conflict.remote)
        check(applied) { "기기 기록이 변경됐습니다. 동기화 후 다시 선택해주세요." }
    }
}
