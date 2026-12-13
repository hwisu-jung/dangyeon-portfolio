package com.example.data.sync

import android.content.Context
import com.example.data.auth.AccountStorage
import com.example.data.local.AppDatabase
import com.example.worker.GlucoseBackupWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class GlucoseBackupState(
    val enabled: Boolean = false, val running: Boolean = false, val lastSuccess: Long = 0,
    val message: String = "", val conflicts: List<GlucoseConflict> = emptyList()
)

class GlucoseBackupManager(
    private val context: Context, private val ownerUid: String?, private val isCurrentOwner: () -> Boolean,
    private val database: AppDatabase,
    cloud: GlucoseSyncRemote? = null,
    private val schedule: () -> Unit = { GlucoseBackupWorker.schedule(context, requireNotNull(ownerUid)) },
    private val stop: () -> Unit = { GlucoseBackupWorker.disable(context, requireNotNull(ownerUid)) },
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    private val prefs = preferences(context, ownerUid)
    private val lock = Mutex()
    private val mutableState = MutableStateFlow(GlucoseBackupState(prefs.getBoolean("enabled", false),
        lastSuccess = prefs.getLong("last_success", 0), message = prefs.getString("message", "").orEmpty()))
    val state = mutableState.asStateFlow()
    private fun ensureOwner() { check(ownerUid != null && isCurrentOwner()) { "로그인 계정이 변경됐습니다." } }
    private fun ensureAllowed() { ensureOwner(); check(prefs.getBoolean("enabled", false)) { "백업이 꺼져 있습니다." } }
    private val remote by lazy { cloud ?: FirestoreGlucoseSyncRemote(requireNotNull(ownerUid), ::ensureOwner) }
    private val engine by lazy { GlucoseSyncEngine(RoomGlucoseSyncLocal(database), remote, ::ensureAllowed) }

    suspend fun enable() = lock.withLock {
        if (quotaPaused()) return@withLock
        runGuarded {
            ensureOwner()
            check(remote.available()) { "현재 계정에서 혈당 백업을 사용할 수 없습니다. 기존 기록은 기기에 보관됩니다." }
            remote.setEnabled(true)
            ensureOwner()
            check(prefs.edit().putBoolean("enabled", true).putBoolean("pending_disable", false).commit())
            mutableState.value = mutableState.value.copy(enabled = true)
            schedule()
            syncLocked()
        }
    }

    /** Stop local uploads immediately, even without network. Persist remote disable for retry. */
    fun disable() {
        ensureOwner()
        check(prefs.edit().putBoolean("enabled", false).putBoolean("pending_disable", true).commit())
        mutableState.value = mutableState.value.copy(enabled = false, conflicts = emptyList(), message = "이 기기의 백업을 중지했습니다. 연결 시 계정의 서버 백업도 중지되며 기존 서버 기록은 유지됩니다.")
        stop()
    }

    suspend fun clearDeviceData() = lock.withLock {
        ensureOwner()
        check(!prefs.getBoolean("enabled", false)) { "먼저 혈당 기록 백업을 꺼주세요. 서버에 저장된 기록은 백업을 다시 켜면 복원됩니다." }
        check(prefs.edit().remove("remote_checkpoint_ms").commit())
        withContext(Dispatchers.IO) { database.clearAllTables() }
    }

    suspend fun sync(): Boolean = lock.withLock {
        if (quotaPaused()) return@withLock false
        runGuarded {
            ensureOwner()
            if (prefs.getBoolean("pending_disable", false)) {
                remote.setEnabled(false)
                check(prefs.edit().putBoolean("pending_disable", false).commit())
            }
            if (!prefs.getBoolean("enabled", false)) {
                // A successful pending opt-out must not leave the UI stuck on "연결 중…".
                val message = "백업이 꺼져 있습니다. 기존 서버 기록은 유지됩니다."
                prefs.edit().putString("message", message).apply()
                mutableState.value = mutableState.value.copy(message = message)
                return@runGuarded false
            }
            syncLocked()
        } ?: false
    }

    suspend fun resolve(conflict: GlucoseConflict, useDevice: Boolean) = lock.withLock {
        if (quotaPaused()) return@withLock
        runGuarded { engine.resolve(conflict, useDevice); syncLocked() }
    }

    private suspend fun syncLocked(): Boolean {
        ensureAllowed()
        check(remote.available()) { "현재 계정에서 혈당 백업을 사용할 수 없습니다. 기기 기록은 보관됩니다." }
        if (!remote.isEnabled()) {
            check(prefs.edit().putBoolean("enabled", false).commit())
            mutableState.value = mutableState.value.copy(enabled = false, conflicts = emptyList(), message = "계정의 서버 백업이 꺼져 있습니다. 다시 사용하려면 백업을 켜주세요.")
            return false
        }
        val cursor = prefs.getLong("remote_checkpoint_ms", -1).takeIf { it >= 0 }
        val result = engine.sync(cursor)
        ensureAllowed()
        val completed = result.conflicts.isEmpty() && !result.changedWhileSyncing
        val now = if (completed) nowMillis() else mutableState.value.lastSuccess
        val message = when {
            result.conflicts.isNotEmpty() -> "서로 다른 수정본이 있습니다. 유지할 기록을 선택해주세요."
            result.changedWhileSyncing -> "새 변경 사항을 다음 동기화에서 반영합니다."
            else -> "혈당 기록 백업·복원을 완료했습니다."
        }
        val edit = prefs.edit().remove(BackupQuotaPolicy.RETRY_AFTER).putLong("last_success", now).putString("message", message)
        result.checkpointMillis?.let { edit.putLong("remote_checkpoint_ms", it) }
        check(edit.commit())
        mutableState.value = mutableState.value.copy(lastSuccess = now, message = message, conflicts = result.conflicts)
        return result.changedWhileSyncing
    }

    private fun quotaPaused(): Boolean {
        ensureOwner()
        val paused = prefs.getLong(BackupQuotaPolicy.RETRY_AFTER, 0) > nowMillis()
        if (paused) mutableState.value = mutableState.value.copy(message = BackupQuotaPolicy.MESSAGE)
        return paused
    }

    private suspend fun <T> runGuarded(block: suspend () -> T): T? {
        mutableState.value = mutableState.value.copy(running = true, message = "연결 중…")
        return try { block() } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val quota = BackupQuotaPolicy.isQuotaError(e)
            if (quota) prefs.edit().putLong(BackupQuotaPolicy.RETRY_AFTER, nowMillis() + BackupQuotaPolicy.COOLDOWN_MS).commit()
            val message = when {
                quota -> BackupQuotaPolicy.MESSAGE
                e is IllegalStateException -> e.message ?: "동기화 상태를 확인해주세요."
                e is IllegalArgumentException || e is java.time.DateTimeException -> "날짜·시간·혈당 등 기록 형식을 확인해주세요. 기기 기록은 보존됩니다."
                else -> "서버에 연결하지 못했습니다. 연결 후 다시 시도합니다. 기기 기록은 보존됩니다."
            }
            prefs.edit().putString("message", message).apply()
            mutableState.value = mutableState.value.copy(message = message)
            throw e
        } finally { mutableState.value = mutableState.value.copy(running = false, enabled = prefs.getBoolean("enabled", false)) }
    }

    companion object {
        fun preferences(context: Context, uid: String?) = context.getSharedPreferences("glucose_backup_${AccountStorage.key(uid)}", Context.MODE_PRIVATE)
    }
}
