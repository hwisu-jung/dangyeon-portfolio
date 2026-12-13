package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters
import com.example.R

class MedicationReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val ownerUid = inputData.getString("ownerUid")
        if (!com.example.data.auth.AccountStorage.ownsSession(ownerUid,
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid)) return Result.success()
        val account = (applicationContext as com.example.YakSokApplication).container
        if (account.ownerUid != ownerUid) return Result.success()
        val medication = account.medicationRepository.getMedicationById(inputData.getLong("medicationId", -1L))
            ?: return Result.success()
        showNotification(applicationContext, medication.id, medication.name, medication.alarmType, ownerUid!!)
        // This work is still running, so REPLACE would cancel it. APPEND starts the next one when this one succeeds.
        ReminderManager.scheduleMedicationReminder(applicationContext, medication, ownerUid, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private fun showNotification(context: Context, medicationId: Long, medicationName: String, alarmType: String, ownerUid: String) {
        val channelId = "yak_sok_alarm_channel_v4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "전면 복약 알림"
            val descriptionText = "설정된 복약 시간에 전체 화면 알림을 보냅니다."
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(channelId, name, importance).apply {
                description = descriptionText
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }

        val notificationId = System.currentTimeMillis().toInt()
        
        val intent = Intent(context, MedicationLogReceiver::class.java).apply {
            action = "ACTION_MARK_TAKEN"
            putExtra("ownerUid", ownerUid)
            putExtra("medicationId", medicationId)
            putExtra("notificationId", notificationId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentIntent = Intent(context, com.example.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val mainPendingIntent = PendingIntent.getActivity(
            context,
            notificationId + 1,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("당연 복약 알림")
            .setContentText("[$medicationName] 복용 시간을 확인해 주세요.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(mainPendingIntent)
            .addAction(R.mipmap.ic_launcher, "복용 완료", pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_ALARM)

        if (alarmType == "FULL_SCREEN") {
            val fullScreenIntent = Intent(context, com.example.ui.screens.medication.FullScreenAlarmActivity::class.java).apply {
                putExtra("ownerUid", ownerUid)
                putExtra("medicationId", medicationId)
                putExtra("medicationName", medicationName)
                putExtra("notificationId", notificationId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            val fullScreenPendingIntent = PendingIntent.getActivity(
                context,
                notificationId + 2,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(fullScreenPendingIntent, true)
            
            if (android.provider.Settings.canDrawOverlays(context)) {
                try {
                    context.startActivity(fullScreenIntent)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else {
                try {
                    // Try to send the intent directly to force the activity to show if the device is unlocked and our app can launch activities
                    fullScreenPendingIntent.send()
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        if (!com.example.data.auth.AccountStorage.ownsSession(ownerUid,
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid)) return
        with(NotificationManagerCompat.from(context)) {
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                notify(notificationId, builder.build())
            }
        }
    }
}
