package com.example.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.example.YakSokApplication
import com.example.util.DateUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.app.NotificationManager
import kotlinx.coroutines.flow.firstOrNull

class MedicationLogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ownerUid = intent.getStringExtra("ownerUid")
        if (!com.example.data.auth.AccountStorage.ownsSession(ownerUid,
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid)) return
        val medicationId = intent.getLongExtra("medicationId", -1L)
        val notificationId = intent.getIntExtra("notificationId", -1)
        val action = intent.action

        if (medicationId != -1L && action == "ACTION_MARK_TAKEN") {
            val app = context.applicationContext as YakSokApplication
            val account = app.container
            if (account.ownerUid != ownerUid) return
            val logDao = account.medicationRepository

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
              try {
                val today = DateUtils.getCurrentDateString()
                // We need to find the log for today and this medication
                // But wait, the repo only has getLogsForDate which returns Flow
                // We might need to get it differently or just collect the first one
                val logs = logDao.getLogsForDate(today).firstOrNull()
                val targetLog = logs?.find { it.medicationId == medicationId }
                if (targetLog != null && !targetLog.taken) {
                    logDao.updateLog(targetLog.copy(
                        taken = true,
                        takenAt = System.currentTimeMillis()
                    ))
                }
              } finally { pendingResult.finish() }
            }

            Toast.makeText(context, "복용이 완료되었습니다.", Toast.LENGTH_SHORT).show()
            
            if (notificationId != -1) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(notificationId)
            }
        }
    }
}
