package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

@Composable
fun GemmaLicenseDialog(
    onDismissRequest: () -> Unit,
    onAgree: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                "Google Gemma 3 라이선스 동의",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Slate900
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "이 애플리케이션은 기기 내장형 AI 분석을 위해 Google의 Gemma 3 (LiteRT) 모델을 사용합니다. 모델 다운로드 및 사용을 위해 아래 약관에 동의해야 합니다.",
                    fontSize = 14.sp,
                    color = Slate700,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                
                Card(
                    colors = CardDefaults.cardColors(containerColor = Slate50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "1. 본 모델은 Google의 라이선스 정책에 따라 제공됩니다.\n2. 생성된 AI 결과물은 의료적 진단을 대체할 수 없으며, 참고용으로만 활용해야 합니다.\n3. 모델 파일(약 250MB) 다운로드는 Wi-Fi 환경을 권장합니다.",
                        fontSize = 13.sp,
                        color = Slate600,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAgree,
                colors = ButtonDefaults.buttonColors(containerColor = AppleBlue)
            ) {
                Text("동의하고 다운로드", color = White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("취소", color = Slate600)
            }
        },
        containerColor = White
    )
}
