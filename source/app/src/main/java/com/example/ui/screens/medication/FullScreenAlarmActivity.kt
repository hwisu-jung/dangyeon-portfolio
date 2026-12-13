package com.example.ui.screens.medication

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.BackgroundColor
import com.example.ui.theme.Slate900
import com.example.ui.theme.YakSokDMTheme
import androidx.compose.animation.core.animateFloat
import kotlinx.coroutines.flow.firstOrNull
import com.example.YakSokApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

class FullScreenAlarmActivity : ComponentActivity() {

    private var mediaPlayer: android.media.MediaPlayer? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        if (!ownsCurrentSession()) { finish(); return }
        lifecycleScope.launch {
            (application as YakSokApplication).authManager.currentUser.collect {
                if (!ownsCurrentSession()) { stopAlarm(); finish() }
            }
        }
        turnScreenOnAndKeyguardOff()

        val medicationId = intent.getLongExtra("medicationId", -1L)
        val medicationName = intent.getStringExtra("medicationName") ?: "약"
        val notificationId = intent.getIntExtra("notificationId", 0)

        playAlarmSoundAndVibrate()

        setContent {
            YakSokDMTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BackgroundColor
                ) {
                    AlarmScreen(
                        medicationName = medicationName,
                        onDismiss = {
                            stopAlarm()
                            finish()
                        },
                        onMarkTaken = {
                            stopAlarm()
                            markTaken(medicationId)
                            finish()
                        }
                    )
                }
            }
        }
    }

    private fun playAlarmSoundAndVibrate() {
        try {
            val alarmUri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            
            mediaPlayer = android.media.MediaPlayer().apply {
                setDataSource(applicationContext, alarmUri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                } else {
                    @Suppress("DEPRECATION")
                    setAudioStreamType(AudioManager.STREAM_ALARM)
                }
                isLooping = true
                prepare()
                start()
            }
            
            vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 500), 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(longArrayOf(0, 500, 500), 0)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun stopAlarm() {
        try {
            mediaPlayer?.run {
                if (isPlaying) stop()
                release()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        mediaPlayer = null
        vibrator?.cancel()
    }

    private fun ownsCurrentSession() = com.example.data.auth.AccountStorage.ownsSession(
        intent.getStringExtra("ownerUid"), (application as YakSokApplication).authManager.currentUser.value?.uid
    )

    private fun markTaken(medicationId: Long) {
        if (!ownsCurrentSession()) return
        val app = application as YakSokApplication
        val account = app.container
        if (account.ownerUid != intent.getStringExtra("ownerUid")) return
        val repository = account.medicationRepository
        val todayDate = com.example.util.DateUtils.getCurrentDateString()
        
        CoroutineScope(Dispatchers.IO).launch {
            val logs = repository.getLogsForDate(todayDate).firstOrNull()
            val log = logs?.find { it.medicationId == medicationId }
            if (log != null && !log.taken) {
                repository.updateLog(log.copy(taken = true, takenAt = System.currentTimeMillis()))
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAlarm()
        turnScreenOffAndKeyguardOn()
    }

    private fun turnScreenOnAndKeyguardOff() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        or WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
            )
        }

        with(getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                requestDismissKeyguard(this@FullScreenAlarmActivity, null)
            }
        }
    }

    private fun turnScreenOffAndKeyguardOn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(false)
            setTurnScreenOn(false)
        } else {
            @Suppress("DEPRECATION")
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        or WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
            )
        }
    }
}

@Composable
fun AlarmScreen(medicationName: String, onDismiss: () -> Unit, onMarkTaken: () -> Unit) {
    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "DangCoachFloat")
    val floatOffset = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 12f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(1500, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "FloatY"
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.img_dang_coach_normal),
            contentDescription = "당코치",
            modifier = Modifier
                .size(180.dp)
                .offset(y = floatOffset.value.dp)
        )
        
        Spacer(modifier = Modifier.height(24.dp))
        
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .background(com.example.ui.theme.AppleBlue.copy(alpha = 0.1f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text("복약 알람", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = com.example.ui.theme.AppleBlue)
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Text(
                    text = medicationName, 
                    fontSize = 28.sp, 
                    fontWeight = FontWeight.Bold, 
                    color = com.example.ui.theme.Slate900,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    lineHeight = 36.sp
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Text(
                    text = "지금 바로 복용할 시간입니다!", 
                    fontSize = 18.sp, 
                    color = com.example.ui.theme.Slate600,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        
        Spacer(modifier = Modifier.height(48.dp))
        
        Button(
            onClick = onMarkTaken,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = com.example.ui.theme.AppleBlue),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 0.dp)
        ) {
            Text("복용 완료하기", fontSize = 20.sp, color = Color.White, fontWeight = FontWeight.Bold)
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
        ) {
            Text("나중에 먹기", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = com.example.ui.theme.Slate500)
        }
    }
}
