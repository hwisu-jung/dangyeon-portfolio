package com.example.worker

import android.content.Context
import androidx.work.*
import com.example.YakSokApplication
import com.example.data.auth.AccountStorage
import com.example.data.sync.GlucoseBackupManager
import com.example.data.sync.BackupQuotaPolicy
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class GlucoseBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString("ownerUid") ?: return Result.success()
        val app = applicationContext as YakSokApplication
        if (!AccountStorage.ownsSession(uid, app.authManager.currentUser.value?.uid)) {
            cancelPeriodic(applicationContext, uid)
            return Result.success()
        }
        val container = app.container
        if (container.ownerUid != uid) {
            cancelPeriodic(applicationContext, uid)
            return Result.success()
        }
        val prefs = GlucoseBackupManager.preferences(applicationContext, uid)
        if (prefs.getLong(BackupQuotaPolicy.RETRY_AFTER, 0) > System.currentTimeMillis()) {
            return Result.retry()
        }
        return try {
            val retry = container.glucoseBackup.sync()
            if (!container.glucoseBackup.state.value.enabled) cancelPeriodic(applicationContext, uid)
            if (retry) Result.retry() else Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (BackupQuotaPolicy.isQuotaError(e)) {
                return Result.retry()
            }
            val pendingDisable = GlucoseBackupManager.preferences(applicationContext, uid).getBoolean("pending_disable", false)
            if (pendingDisable || runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        private fun name(uid: String) = "glucose_backup_${AccountStorage.key(uid)}"
        private fun cancelPeriodic(context: Context, uid: String) {
            WorkManager.getInstance(context).cancelUniqueWork(name(uid) + "_periodic")
        }
        fun resume(context: Context, uid: String?) {
            if (uid == null) return
            if (GlucoseBackupManager.preferences(context, uid).getBoolean("enabled", false)) schedule(context, uid)
            else request(context, uid)
        }
        fun schedule(context: Context, uid: String) {
            val data = workDataOf("ownerUid" to uid)
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(name(uid) + "_periodic", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<GlucoseBackupWorker>(15, TimeUnit.MINUTES).setInputData(data).setConstraints(network).build())
            request(context, uid)
        }
        fun request(context: Context, uid: String?) {
            if (uid == null) return
            val prefs = GlucoseBackupManager.preferences(context, uid)
            if (!prefs.getBoolean("enabled", false) && !prefs.getBoolean("pending_disable", false)) return
            val delay = maxOf(prefs.getLong(BackupQuotaPolicy.RETRY_AFTER, 0) - System.currentTimeMillis(), 0L)
            WorkManager.getInstance(context).enqueueUniqueWork(name(uid) + if (delay > 0) "_deferred" else "", if (delay > 0) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<GlucoseBackupWorker>().setInputData(workDataOf("ownerUid" to uid))
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
        }
        fun disable(context: Context, uid: String) {
            val work = WorkManager.getInstance(context)
            cancelPeriodic(context, uid)
            work.cancelUniqueWork(name(uid))
            request(context, uid)
        }
    }
}
