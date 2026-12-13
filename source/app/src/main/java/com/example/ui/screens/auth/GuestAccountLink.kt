package com.example.ui.screens.auth

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.example.YakSokApplication
import com.google.android.gms.auth.api.signin.GoogleSignIn
import kotlinx.coroutines.launch

@Composable
fun GuestAccountLink() {
    val app = LocalContext.current.applicationContext as YakSokApplication
    val user by app.authManager.currentUser.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var requestedUid by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val token = runCatching {
                GoogleSignIn.getSignedInAccountFromIntent(result.data).result?.idToken
            }.getOrNull()
            if (token == null) message = "Google 로그인 정보를 확인하지 못했습니다."
            else scope.launch {
                busy = true
                val linked = app.authManager.linkGuestToGoogle(token, requestedUid.orEmpty())
                message = if (linked.isSuccess) "현재 기록을 유지한 채 Google 계정에 연결했습니다."
                else "계정을 연결하지 못했습니다. 이미 가입한 Google 계정에는 병합하지 않습니다. 기존 게스트 기록은 그대로 보존됩니다."
                busy = false
            }
        }
    }
    if (user?.isAnonymous == true) {
        TextButton(enabled = !busy, onClick = { confirm = true }) { Text("게스트 기록을 Google 계정에 연결") }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("현재 게스트 기록을 유지할까요?") },
        text = { Text("현재 게스트 계정에 Google 로그인을 연결합니다. 이 기기의 기록은 유지되며, 이미 가입된 다른 계정의 기록과 자동 병합하지 않습니다. 클라우드 백업은 아직 제공하지 않습니다.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            requestedUid = user?.uid
            val client = app.authManager.getGoogleSignInClient()
            if (client == null) message = "이 앱의 Google 로그인 설정이 준비되지 않았습니다."
            else launcher.launch(client.signInIntent)
        }) { Text("연결하기") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } }
    )
    message?.let { text -> AlertDialog(
        onDismissRequest = { message = null }, title = { Text("계정 연결") },
        text = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text("확인") } }
    ) }
}
