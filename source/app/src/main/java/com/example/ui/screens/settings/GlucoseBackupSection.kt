package com.example.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.YakSokApplication
import com.example.data.sync.GlucoseConflict
import com.example.data.sync.GlucoseWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun GlucoseBackupSection() {
    val app = LocalContext.current.applicationContext as YakSokApplication
    val manager = remember { app.container.glucoseBackup }
    val state by manager.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf<Pair<GlucoseConflict, Boolean>?>(null) }
    fun launch(block: suspend () -> Unit) { scope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Manager exposes a safe message. */ }
    } }
    SettingsCategory("혈당 기록 백업")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("현재 계정의 혈당 수치·측정 시각·관련 메모를 백업하고 복원합니다. 사진, 복약·생활기록·삼성 헬스·리포트는 아직 백업하지 않습니다.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (state.enabled) "백업 사용 중" else "백업 꺼짐")
            Switch(checked = state.enabled, enabled = !state.running || state.enabled, onCheckedChange = {
                if (it) confirmEnable = true else confirmDisable = true
            })
        }
        if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.message.isNotBlank()) Text(state.message, style = MaterialTheme.typography.bodySmall)
        if (state.lastSuccess > 0) Text("마지막 완료: ${DateFormat.getDateTimeInstance().format(Date(state.lastSuccess))}", style = MaterialTheme.typography.bodySmall)
        if (state.enabled) OutlinedButton(enabled = !state.running, onClick = { launch { manager.sync() } }) {
            Text("지금 백업·복원")
        }
        state.conflicts.forEach { conflict ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("기기: ${recordSummary(conflict.local.json)}")
                    Text("서버: ${recordSummary(conflict.remote?.json)}")
                    Row {
                        TextButton(enabled = !state.running, onClick = { choice = conflict to true }) { Text("기기 기록 유지") }
                        TextButton(enabled = !state.running, onClick = { choice = conflict to false }) { Text("서버 기록 적용") }
                    }
                }
            }
        }
    }
    if (confirmEnable) AlertDialog(onDismissRequest = { confirmEnable = false }, title = { Text("혈당 기록을 백업할까요?") },
        text = { Text("이 기기의 현재 계정에 속한 혈당 기록을 Firebase 서버에 저장하고 서버의 혈당 기록도 가져옵니다. 기록 수정과 삭제도 동기화됩니다. 이전 버전의 소유자가 확인되지 않은 공용 기록과 사진은 포함하지 않습니다. 게스트 계정은 Google 연결 전 로그아웃하면 다시 접근하지 못할 수 있습니다.") },
        confirmButton = { TextButton(onClick = { confirmEnable = false; launch { manager.enable() } }) { Text("동의하고 켜기") } },
        dismissButton = { TextButton(onClick = { confirmEnable = false }) { Text("취소") } })
    if (confirmDisable) AlertDialog(onDismissRequest = { confirmDisable = false }, title = { Text("백업을 중지할까요?") },
        text = { Text("이 기기의 백업을 즉시 중지하고, 연결되면 계정의 서버 백업도 끕니다. 이미 백업한 서버 기록은 삭제되지 않습니다.") },
        confirmButton = { TextButton(onClick = { confirmDisable = false; launch { manager.disable() } }) { Text("중지") } },
        dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("취소") } })
    choice?.let { (conflict, device) -> AlertDialog(onDismissRequest = { choice = null }, title = { Text("선택한 기록을 적용할까요?") },
        text = { Text(if (device) "기기 쪽 변경을 서버에 반영합니다. 서버에서 삭제된 기록을 유지하면 새 기록으로 저장합니다."
            else "기기 기록을 서버의 내용으로 바꿉니다. 서버에서 삭제된 기록은 기기에서도 삭제합니다.") },
        confirmButton = { TextButton(onClick = { choice = null; launch { manager.resolve(conflict, device) } }) { Text("적용") } },
        dismissButton = { TextButton(onClick = { choice = null }) { Text("취소") } }) }
}

private fun recordSummary(json: String?): String = json?.let {
    val r = GlucoseWire.decode(it)
    "${r.date} ${r.time} · ${r.glucoseValue} mg/dL · ${r.measurementType}\n${r.mealMemo}\n${r.memo}"
} ?: "삭제됨 또는 서버 기록 없음"
