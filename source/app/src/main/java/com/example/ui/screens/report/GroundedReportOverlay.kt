package com.example.ui.screens.report

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.ReportAgentCallState
import com.example.data.ai.ReportAgentCallStatus
import com.example.data.ai.ReportAgentRole
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.AppleRed
import com.example.ui.theme.BackgroundColor
import com.example.ui.theme.Slate100
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Slate700
import com.example.ui.theme.Slate900

@Composable
fun GroundedReportExperience(
    phase: GroundedReportPhase,
    report: GroundedReportUiModel?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    animateWriting: Boolean = true
) {
    if (phase == GroundedReportPhase.IDLE) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = BackgroundColor
        ) {
            when (phase) {
                GroundedReportPhase.LOOKING_UP_REFERENCES,
                GroundedReportPhase.GENERATING_REPORT,
                GroundedReportPhase.VERIFYING_NUMBERS -> GroundedReportLoading(phase, onDismiss)

                GroundedReportPhase.SUCCESS -> report?.let {
                    GroundedReportBookResult(it, onDismiss, animateWriting)
                }

                GroundedReportPhase.ERROR -> GroundedReportError(
                    message = errorMessage.orEmpty(),
                    onDismiss = onDismiss,
                    onRetry = onRetry
                )

                GroundedReportPhase.IDLE -> Unit
            }
        }
    }
}

@Composable
fun GroundedReportGenerationLoading(
    generationStep: Int,
    agentCalls: List<ReportAgentCallState>,
    onDismiss: () -> Unit
) {
    val allCompleted = generationStep > 6
    val phase = when (generationStep) {
        in 0..2 -> GroundedReportPhase.LOOKING_UP_REFERENCES
        in 3..4 -> GroundedReportPhase.GENERATING_REPORT
        else -> GroundedReportPhase.VERIFYING_NUMBERS
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = BackgroundColor
        ) {
            GroundedReportLoading(phase, onDismiss, allCompleted, agentCalls)
        }
    }
}

@Composable
private fun GroundedReportLoading(
    phase: GroundedReportPhase,
    onDismiss: () -> Unit,
    allCompleted: Boolean = false,
    agentCalls: List<ReportAgentCallState> = emptyList()
) {
    val steps = listOf(
        GroundedLoadingStep(GroundedReportPhase.LOOKING_UP_REFERENCES, "기록 분석", "입력한 건강 기록과 참고 기준을 함께 확인해요", Icons.Default.Insights),
        GroundedLoadingStep(GroundedReportPhase.GENERATING_REPORT, "리포트 작성", "", Icons.Default.SmartToy),
        GroundedLoadingStep(GroundedReportPhase.VERIFYING_NUMBERS, "최종 검수", "리포트 내용과 출처를 마지막으로 확인해요", Icons.Default.FactCheck)
    )
    val currentIndex = steps.indexOfFirst { it.phase == phase }.coerceAtLeast(0)
    val headerTitle = if (allCompleted) "리포트 생성 완료" else "${steps[currentIndex].title} 중"
    val headerDescription = if (allCompleted) "검수가 끝나 결과 화면을 준비하고 있어요" else steps[currentIndex].description

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.img_dang_coach_doctor),
            contentDescription = null,
            modifier = Modifier.size(190.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            headerTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Slate900
        )
        if (headerDescription.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                headerDescription,
                color = Slate600,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )
        }
        Spacer(Modifier.height(18.dp))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(22.dp),
                    spotColor = AppleBlue.copy(alpha = 0.1f)
                ),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                steps.forEachIndexed { index, step ->
                    GroundedLoadingRow(
                        step = step,
                        complete = allCompleted || index < currentIndex,
                        active = !allCompleted && index == currentIndex
                    )
                }
            }
        }
        val showAgentCalls = agentCalls.isNotEmpty() &&
            (phase == GroundedReportPhase.GENERATING_REPORT ||
                agentCalls.any { it.status != ReportAgentCallStatus.WAITING })
        Spacer(Modifier.height(12.dp))
        if (showAgentCalls) {
            AgentCallPanel(agentCalls)
            Spacer(Modifier.height(12.dp))
        }
        Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppleBlue)
        ) {
            Text(
                "취소",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun AgentCallPanel(agentCalls: List<ReportAgentCallState>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(22.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SmartToy, contentDescription = null, tint = AppleBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("다중 에이전트 분석", color = Slate900, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(10.dp))
            agentCalls.sortedBy { it.callNumber }.forEach { call ->
                AgentCallRow(call)
            }
        }
    }
}

@Composable
private fun AgentCallRow(call: ReportAgentCallState) {
    val label = when (call.role) {
        ReportAgentRole.ENDOCRINE -> "내분비 전문 에이전트"
        ReportAgentRole.NUTRITION -> "영양 전문 에이전트"
        ReportAgentRole.SLEEP_PSYCH -> "심리·수면 전문 에이전트"
        ReportAgentRole.COORDINATOR -> "통합 코디네이터"
    }
    val statusText = when (call.status) {
        ReportAgentCallStatus.WAITING -> "대기"
        ReportAgentCallStatus.CALLING -> "분석 중"
        ReportAgentCallStatus.SUCCEEDED -> "완료"
        ReportAgentCallStatus.SAFE_FALLBACK -> "안전 문구 적용"
    }
    val statusColor = when (call.status) {
        ReportAgentCallStatus.WAITING -> Slate400
        ReportAgentCallStatus.CALLING -> AppleBlue
        ReportAgentCallStatus.SUCCEEDED -> AppleGreen
        ReportAgentCallStatus.SAFE_FALLBACK -> Color(0xFFE28B18)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(22.dp).background(statusColor.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (call.status == ReportAgentCallStatus.CALLING) {
                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = statusColor)
            } else {
                Text("${call.callNumber}", color = statusColor, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
        }
        Spacer(Modifier.width(9.dp))
        Text(label, modifier = Modifier.weight(1f), color = if (call.status == ReportAgentCallStatus.WAITING) Slate500 else Slate700, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(statusText, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun GroundedLoadingRow(
    step: GroundedLoadingStep,
    complete: Boolean,
    active: Boolean
) {
    val targetColor = when {
        complete -> AppleGreen
        active -> AppleBlue
        else -> Slate400
    }
    val color = animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 420),
        label = "loadingStepColor"
    ).value
    val label = when {
        complete -> "${step.title} 완료!"
        active -> "${step.title} 중..."
        else -> step.title
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(color.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(
                targetState = complete,
                animationSpec = tween(durationMillis = 280),
                label = "loadingStepIcon"
            ) { isComplete ->
                Icon(
                    imageVector = if (isComplete) Icons.Default.Check else step.icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            modifier = Modifier.weight(1f),
            color = if (complete || active) Slate900 else Slate400,
            fontWeight = if (complete || active) FontWeight.ExtraBold else FontWeight.Medium
        )
        if (active) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = AppleBlue,
                strokeWidth = 2.5.dp
            )
        }
    }
}

@Composable
private fun GroundedReportResult(
    report: GroundedReportUiModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val generatedAt = remember(report) {
        java.text.SimpleDateFormat("yyyy.MM.dd HH:mm", java.util.Locale.KOREA).format(java.util.Date())
    }
    val navy = Color(0xFF0B1F3A)
    val premiumBlue = Color(0xFF1769E0)
    val gold = Color(0xFFD6AC45)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(38.dp).background(navy, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Insights, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("당연 인사이트", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Slate900)
                Text("개인 건강 기록 분석 리포트", fontSize = 11.sp, color = Slate500)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.linearGradient(listOf(navy, Color(0xFF123C70))),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(22.dp)
            ) {
                Column {
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null, tint = AppleGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("검증 완료", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Text(
                        report.headline,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 31.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(report.summary, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 21.sp)
                    Spacer(Modifier.height(20.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        ReportMetaItem("분석 기간", "최근 ${report.periodDays}일", Color.White)
                        ReportMetaItem("원본 기록", "${report.totalRecordCount}건", Color.White)
                        ReportMetaItem("생성 시각", generatedAt.substring(5), Color.White)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            ProfessionalSectionTitle(
                eyebrow = "NEXT BEST ACTION",
                title = "이번 주 우선 행동",
                description = "분석 결과를 실제 건강관리 행동으로 연결했습니다."
            )
            Spacer(Modifier.height(12.dp))
            report.actions.forEachIndexed { index, action ->
                GroundedActionCard(index + 1, action)
                Spacer(Modifier.height(10.dp))
            }

            if (report.missingRecordTypes.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color(0xFFB8D7FF)),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF2F7FF))
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Insights, contentDescription = null, tint = premiumBlue)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("다음 리포트 정확도 높이기", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Slate900)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "${report.missingRecordTypes.joinToString("·")} 기록을 추가하면 더 많은 패턴을 비교할 수 있어요.",
                                fontSize = 12.sp,
                                color = Slate600,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            } else {
                Spacer(Modifier.height(8.dp))
            }

            ProfessionalSectionTitle(
                eyebrow = "CLINICAL INSIGHTS",
                title = "핵심 지표 분석",
                description = "진료지침 근거와 사용자 기록 계산 결과를 구분해 제공합니다."
            )
            Spacer(Modifier.height(12.dp))
            report.evidence.forEach { evidence ->
                GroundedEvidenceCard(evidence)
                Spacer(Modifier.height(12.dp))
            }

            Spacer(Modifier.height(8.dp))
            ProfessionalSectionTitle(
                eyebrow = "CARE VISIT PREP",
                title = "진료 준비 30초 요약",
                description = "병원에서 핵심 기록을 빠르게 설명하고 필요한 내용을 질문할 수 있어요."
            )
            Spacer(Modifier.height(12.dp))
            DoctorBriefCard(
                report = report,
                onCopy = {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("당연 진료 준비 요약", report.doctorBriefText))
                    android.widget.Toast.makeText(context, "진료 준비 요약을 복사했습니다.", android.widget.Toast.LENGTH_SHORT).show()
                }
            )

            Spacer(Modifier.height(20.dp))
            ProfessionalSectionTitle(
                eyebrow = "METHODOLOGY",
                title = "분석 방법",
                description = "결과가 만들어진 과정을 투명하게 확인할 수 있습니다."
            )
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, Slate100),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                    MethodRow("01", "기록 집계", "선택 기간의 원본 기록을 항목별로 계산")
                    HorizontalDivider(color = Slate100)
                    MethodRow("02", "근거 대조", "진료지침 근거와 사용자 기록 출처를 분리")
                    HorizontalDivider(color = Slate100)
                    MethodRow("03", "숫자 검증", "출력 숫자를 원본 기록·참고치와 재대조")
                }
            }

            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, AppleGreen.copy(alpha = 0.25f)),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFF4FBF7))
            ) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(42.dp).background(AppleGreen.copy(alpha = 0.12f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = null, tint = AppleGreen, modifier = Modifier.size(23.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("수치 무결성 검증", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Slate900)
                            Text("원본과 일치하지 않는 숫자는 결과에서 차단합니다", fontSize = 12.sp, color = Slate600)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AppleGreen, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("기록·참고치와 일치한 숫자 ${report.checkedNumbers.size}개", color = Slate700, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    if (report.checkedNumbers.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("검증값  ${report.checkedNumbers.joinToString("  ·  ")}", fontSize = 12.sp, color = Slate600)
                    }
                    if (report.blockedNumbers.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("차단한 숫자: ${report.blockedNumbers.joinToString(", ")}", color = AppleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "본 리포트는 사용자가 입력한 기록과 명시된 참고 자료를 기반으로 생성된 건강관리 정보이며, 의료진의 진단 또는 치료를 대신하지 않습니다.",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = Slate500,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun GroundedEvidenceCard(evidence: GroundedEvidenceUiModel) {
    val isGuideline = evidence.sourceType == EvidenceSourceType.GUIDELINE
    val sourceColor = if (isGuideline) Color(0xFF1769E0) else Color(0xFF14835B)
    val statusColor = when (evidence.status) {
        EvidenceStatus.ATTENTION -> AppleRed
        EvidenceStatus.REVIEW -> Color(0xFFE28B18)
        EvidenceStatus.GOOD -> AppleGreen
        EvidenceStatus.NEUTRAL -> Slate600
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Slate100),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(evidence.title, modifier = Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Slate700)
                Text(
                    evidence.statusLabel,
                    modifier = Modifier.background(statusColor.copy(alpha = 0.1f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(evidence.valueText, fontSize = 29.sp, fontWeight = FontWeight.Black, color = Slate900)
            Spacer(Modifier.height(12.dp))
            Text(evidence.interpretation, color = Slate700, fontSize = 14.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Slate100)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier.size(34.dp).background(sourceColor.copy(alpha = 0.09f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Description, contentDescription = null, tint = sourceColor, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(evidence.sourceDocument, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Slate900)
                    val detail = if (isGuideline) {
                        listOfNotNull(
                            evidence.sourcePage?.let { "p.$it" } ?: "페이지 정보 연동 대기",
                            evidence.sourceSection
                        ).joinToString(" · ")
                    } else {
                        "사용자가 입력한 원본 기록에서 직접 계산"
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(detail, fontSize = 11.sp, color = Slate600)
                }
            }
        }
    }
}

@Composable
private fun ReportMetaItem(label: String, value: String, color: Color) {
    Column {
        Text(label, fontSize = 9.sp, color = color.copy(alpha = 0.55f), fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        Text(value, fontSize = 12.sp, color = color, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun ProfessionalSectionTitle(
    eyebrow: String,
    title: String,
    description: String
) {
    Column {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Slate900)
        Spacer(Modifier.height(5.dp))
        Text(description, fontSize = 12.sp, color = Slate600, lineHeight = 18.sp)
    }
}

@Composable
private fun MethodRow(index: String, title: String, description: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(index, modifier = Modifier.width(30.dp), fontSize = 11.sp, color = AppleBlue, fontWeight = FontWeight.Black)
        Column {
            Text(title, fontSize = 14.sp, color = Slate900, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(description, fontSize = 11.sp, color = Slate600)
        }
    }
}

@Composable
private fun GroundedActionCard(
    index: Int,
    action: GroundedActionUiModel
) {
    val accent = if (action.isPriority) AppleRed else AppleBlue
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.22f)),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(Modifier.padding(17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).background(accent.copy(alpha = 0.1f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(index.toString().padStart(2, '0'), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    action.timeframe,
                    modifier = Modifier.background(Slate100, RoundedCornerShape(12.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
                    color = Slate700,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                if (action.isPriority) {
                    Spacer(Modifier.width(7.dp))
                    Text("우선", color = AppleRed, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(action.title, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Slate900, lineHeight = 22.sp)
            Spacer(Modifier.height(7.dp))
            Text(action.description, fontSize = 13.sp, color = Slate700, lineHeight = 19.sp)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Flag, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(action.reason, fontSize = 11.sp, color = Slate600, lineHeight = 17.sp)
            }
        }
    }
}

@Composable
private fun DoctorBriefCard(
    report: GroundedReportUiModel,
    onCopy: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color(0xFFB8D7FF)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF4F8FF))
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(42.dp).background(AppleBlue.copy(alpha = 0.1f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.QuestionAnswer, contentDescription = null, tint = AppleBlue, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column {
                    Text("의료진에게 확인할 질문", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Slate900)
                    Text("내 기록에 맞춰 자동으로 정리했어요", fontSize = 11.sp, color = Slate600)
                }
            }
            Spacer(Modifier.height(14.dp))
            report.doctorQuestions.forEachIndexed { index, question ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier.size(22.dp).background(AppleBlue, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${index + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(question, modifier = Modifier.weight(1f), fontSize = 13.sp, color = Slate700, lineHeight = 19.sp)
                }
            }
            Spacer(Modifier.height(13.dp))
            Button(
                onClick = onCopy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B1F3A))
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("진료용 요약 복사", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun GroundedReportError(
    message: String,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = AppleRed, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(20.dp))
        Text("리포트를 만들지 못했어요", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Slate900)
        Spacer(Modifier.height(10.dp))
        Text(message, color = Slate600, textAlign = TextAlign.Center)
        Spacer(Modifier.height(26.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppleBlue)
        ) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("다시 시도", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
            Text("닫기", fontWeight = FontWeight.Bold)
        }
    }
}

private data class GroundedLoadingStep(
    val phase: GroundedReportPhase,
    val title: String,
    val description: String,
    val icon: ImageVector
)
