package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

enum class AiTransferPurpose { REPORT, PRESCRIPTION }

/** Consent is requested for each transmission; dismissing never starts an AI request. */
@Composable
fun AiTransferConsentDialog(
    purpose: AiTransferPurpose,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI 분석을 위해 정보를 전송할까요?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(when (purpose) {
                    AiTransferPurpose.REPORT -> "건강 리포트를 만들기 위해 선택한 기간, 건강 점수, 평균 공복·식후 혈당, 복약 이행률, 평균 수면·운동·수분 섭취량을 전송합니다. 입력하지 않은 항목은 제외되며 이름과 메모, 기록 원문은 보내지 않습니다."
                    AiTransferPurpose.PRESCRIPTION -> "약 이름·복용량·복용 시점을 인식하기 위해 선택한 처방전·약 봉투 사진을 전송합니다. 사진에 이름·병원명 등 개인정보가 있으면 먼저 가려 주세요. 인식 결과는 직접 확인한 뒤 저장해 주세요."
                })
                Text("정보는 Cloudflare에서 운영되는 약속 AI 서버를 거쳐 Google Gemini로 전달되어 처리됩니다. 로그인 인증 정보는 서버의 요청자 확인에 사용합니다.")
                Text("중복 전송을 막기 위해 서버는 AI 응답을 최대 10분간 임시 보관합니다. Google에서의 입력·응답 이용과 보관은 API 요금제 및 해당 서비스의 데이터 처리 정책에 따라 달라집니다.")
                TextButton(onClick = { uriHandler.openUri("https://ai.google.dev/gemini-api/terms") }) {
                    Text("Google 데이터 처리 정책 보기")
                }
                Text("동의는 이번 전송에만 적용됩니다. 동의하지 않거나 AI를 사용할 수 없어도 기존 기록 조회와 수기 입력·저장은 계속 사용할 수 있습니다.")
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("동의하고 전송") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("전송 안 함") } }
    )
}
