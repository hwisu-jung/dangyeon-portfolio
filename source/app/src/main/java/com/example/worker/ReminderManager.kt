package com.example.worker

import android.content.Context
import androidx.work.*
import com.example.data.local.entity.Medication
import java.util.concurrent.TimeUnit
import java.util.Calendar

object ReminderManager {
    fun scheduleMedicationReminder(
        context: Context,
        medication: Medication,
        ownerUid: String?,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
    ) {
        if (ownerUid == null) return
        val now = Calendar.getInstance()
        val next = nextReminderAt(medication, now) ?: return

        val workRequest = OneTimeWorkRequestBuilder<MedicationReminderWorker>()
            .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("ownerUid" to ownerUid, "medicationId" to medication.id))
            .addTag(workName(ownerUid, medication.id))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(workName(ownerUid, medication.id), policy, workRequest)
    }

    fun cancelReminder(context: Context, medicationId: Long, ownerUid: String? = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid) {
        if (ownerUid == null) return
        WorkManager.getInstance(context).cancelUniqueWork(workName(ownerUid, medicationId))
    }

    internal fun nextReminderAt(medication: Medication, now: Calendar): Calendar? {
        if (!medication.active || medication.alarmType == "NONE") return null
        val days = medication.daysOfWeek.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        val candidate = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, medication.hour)
            set(Calendar.MINUTE, medication.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        repeat(8) {
            if (candidate.after(now) && candidate.get(Calendar.DAY_OF_WEEK) in days) return candidate
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    private fun workName(ownerUid: String, medicationId: Long) =
        "medication_${com.example.data.auth.AccountStorage.key(ownerUid)}_$medicationId"
}
