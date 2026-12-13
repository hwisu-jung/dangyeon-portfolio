package com.example.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Acknowledges server receipt only. Never represents a request as completed deletion. */
@Composable
fun PrivacySection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    fun openPage(path: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/privacy")))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "브라우저에서 example-firebase-project.web.app을 열어주세요.", Toast.LENGTH_LONG).show()
        }
    }
    SettingsCategory("개인정보 및 계정")
    ListItem(headlineContent = { Text("개인정보처리방침") },
        modifier = Modifier.clickable { openPage("privacy.html") })
    ListItem(headlineContent = { Text("계정 및 데이터 삭제 요청") },
        supportingContent = { Text("계정과 서버에 저장된 관련 데이터 삭제 요청") },
        modifier = Modifier.clickable(enabled = !sending) { confirm = true })
    ListItem(headlineContent = { Text("삭제 절차·문의") },
        supportingContent = { Text("앱을 사용하지 못해도 웹에서 요청 가능") },
        modifier = Modifier.clickable { openPage("delete-account.html") })
    if (confirm) AlertDialog(
        onDismissRequest = { if (!sending) confirm = false },
        title = { Text("계정 삭제를 요청할까요?") },
        text = { Column {
            Text("운영팀에 현재 로그인한 계정의 삭제를 요청합니다. 처리되면 계정·프로필·서버 백업 및 이전 업로드 파일을 복구할 수 없습니다. 요청 즉시 삭제되는 것은 아닙니다.")
            Text("기기에만 저장된 기록과 다른 앱의 데이터는 원격 삭제되지 않습니다. 필요한 기록을 보관한 후 앱의 저장공간을 지워주세요. Google 계정 자체는 삭제되지 않습니다.")
        } },
        confirmButton = { TextButton(enabled = !sending, onClick = {
            sending = true
            scope.launch {
                try {
                    val uid = FirebaseAuth.getInstance().currentUser?.uid
                        ?: error("로그인이 필요합니다.")
                    val db = FirebaseFirestore.getInstance()
                    val reference = db.collection("account_deletion_requests").document(uid)
                    // Transactions require a live connection; an offline queue is not receipt.
                    withTimeout(20_000) {
                        db.runTransaction { transaction ->
                            check(FirebaseAuth.getInstance().currentUser?.uid == uid)
                            if (!transaction.get(reference).exists()) {
                                transaction.set(reference, mapOf("requestedAt" to FieldValue.serverTimestamp(),
                                    "status" to "requested", "schemaVersion" to 1))
                            }
                        }.await()
                    }
                    result = "삭제 요청이 서버에 접수되어 있습니다. 운영팀이 확인 후 처리합니다. 진행 문의: support@example.invalid"
                    confirm = false
                } catch (error: CancellationException) {
                    if (error is kotlinx.coroutines.TimeoutCancellationException) {
                        result = "접수 여부를 확인하지 못했습니다. 연결 후 다시 요청하거나 삭제 절차·문의 페이지를 이용해주세요."
                    } else throw error
                } catch (_: Exception) {
                    result = "요청을 확인하지 못했습니다. 연결과 로그인 상태를 확인하거나 삭제 절차·문의 페이지를 이용해주세요."
                } finally { sending = false }
            }
        }) { Text(if (sending) "접수 확인 중…" else "삭제 요청") } },
        dismissButton = { TextButton(enabled = !sending, onClick = { confirm = false }) { Text("취소") } }
    )
    result?.let { message -> AlertDialog(onDismissRequest = { result = null },
        title = { Text("계정 삭제 요청 안내") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { result = null }) { Text("확인") } }) }
}
