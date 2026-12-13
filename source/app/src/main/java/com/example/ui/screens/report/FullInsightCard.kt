package com.example.ui.screens.report

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.MetricTrend
import com.example.data.ai.ReportEvidence
import com.example.data.ai.ReportEvidenceType
import com.example.data.ai.ReportNumberMatch
import com.example.data.ai.ReportNumberSourceType
import com.example.data.ai.ReportNumericVerification
import com.example.data.ai.ReportPayload
import com.example.data.ai.ReportScoreBreakdown
import com.example.data.ai.ReportScoreComponent
import com.example.data.ai.ReportScoreContribution
import com.example.data.ai.ReportTone
import com.example.data.ai.ReportValidation
import com.example.data.ai.ReportValidationStatus
import com.example.data.ai.TrendDirection
import com.example.data.ai.pageSpecificSourceUrl
import com.example.data.local.entity.ReportInsight
import com.example.ui.theme.Slate800
import com.example.ui.theme.Slate900
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Slate700
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val COORDINATOR_ADVICE_ITEM_COUNT = 3
private val EVIDENCE_OVERVIEW_CARD_HEIGHT = 68.dp

@Composable
fun FullInsightDialog(
    insight: ReportInsight,
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {},
    reopenCustomTips: Boolean = false,
    onCustomTipsDismissed: () -> Unit = {},
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                FullInsightCard(
                    insight = insight,
                    onNavigate = onNavigate,
                    reopenCustomTips = reopenCustomTips,
                    onCustomTipsDismissed = onCustomTipsDismissed,
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .fillMaxHeight(0.96f)
                        .clickable(onClick = {}),
                    onClose = onDismiss
                )
            }
        }
    }
}

@Composable
fun FullInsightCard(
    insight: ReportInsight,
    modifier: Modifier = Modifier,
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {},
    reopenCustomTips: Boolean = false,
    onCustomTipsDismissed: () -> Unit = {},
    onClose: () -> Unit = {}
) {
    val payload = remember(insight.actionPlan) {
        runCatching {
            kotlinx.serialization.json.Json.decodeFromString(
                ReportPayload.serializer(),
                insight.actionPlan
            )
        }.getOrNull()
    }
    val tone = payload?.tone ?: runCatching {
        insight.toneString?.let(ReportTone::valueOf)
    }.getOrNull() ?: ReportTone.ENCOURAGE
    val theme = themeOf(tone)
    val mascotRes = when (tone) {
        ReportTone.PRAISE -> R.drawable.img_dang_coach_best_cutout
        ReportTone.ENCOURAGE -> R.drawable.img_dang_coach_cheer_cutout
        ReportTone.WARN -> R.drawable.img_dang_coach_warning_cutout
    }
    val score = payload?.scoreBreakdown?.total?.coerceIn(0, 100)
        ?: insight.score?.coerceIn(0, 100)
    val reportMetrics = listOfNotNull(payload?.metric1, payload?.metric2)
    val premealMetric = reportMetrics.firstOrNull {
        it.label.contains("공복") || it.label.contains("식전")
    }
    val postmealMetric = reportMetrics.firstOrNull { it.label.contains("식후") }
    val medicationMetric = reportMetrics.firstOrNull { it.label.contains("복약") }
    val medicationRate = medicationMetric?.value.normalizedMetricValue()
        ?.toDoubleOrNull()
        ?.roundToInt()
        ?.coerceIn(0, 100)
        ?: payload?.scoreBreakdown?.components
        ?.firstOrNull { it.component == ReportScoreComponent.MEDICATION }
        ?.score
        ?.coerceIn(0, 100)
    val reportSummary = payload?.interpretation
        ?.takeIf(String::isNotBlank)
        ?: insight.summary.takeIf(String::isNotBlank)
        ?: insight.title.takeIf(String::isNotBlank)
    val coordinatorAdvice = payload?.coordinatorAdvice
        ?.takeIf(String::isNotBlank)
        ?: insight.advice.takeIf(String::isNotBlank)

    var showTips by rememberSaveable(insight.id, insight.timestamp) {
        mutableStateOf(reopenCustomTips)
    }
    var showEvidenceOverview by remember { mutableStateOf(false) }

    LaunchedEffect(reopenCustomTips) {
        if (reopenCustomTips) showTips = true
    }

    OutlinedCard(
        modifier = modifier.animateContentSize(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.outlinedCardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, theme.accentColor.copy(alpha = 0.20f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.backgroundBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.Top
                ) {
                    ReportHealthScoreHero(
                        summary = reportSummary.orEmpty(),
                        healthScore = score,
                        mascotRes = mascotRes,
                        accentColor = theme.accentColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(242.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Spacer(modifier = Modifier.weight(1f))

                    ReportMetricCardsRow(
                        premealMetric = premealMetric,
                        postmealMetric = postmealMetric,
                        medicationRate = medicationRate
                    )

                    Spacer(modifier = Modifier.height(7.dp))

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 6.dp,
                                shape = MaterialTheme.shapes.large,
                                spotColor = AppleBlue.copy(alpha = 0.1f)
                            ),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = Color.White.copy(alpha = 0.92f)
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.5.dp),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "당코치의 조언",
                                style = MaterialTheme.typography.titleMedium,
                                color = theme.accentColor,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(0.5.dp))
                            ReportAdviceItems(
                                advice = coordinatorAdvice
                                    ?: "전문가 통합 조언 결과가 없습니다.",
                                accentColor = theme.accentColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showEvidenceOverview = true },
                            enabled = payload != null &&
                                (payload.evidence.isNotEmpty() || payload.scoreBreakdown != null),
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = MaterialTheme.shapes.large,
                            border = BorderStroke(1.5.dp, theme.accentColor),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.White.copy(alpha = 0.90f),
                                contentColor = theme.accentColor
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "판단 근거 보기",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = { showTips = true },
                            enabled = payload?.tips?.isNotEmpty() == true,
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = theme.accentColor),
                            shape = MaterialTheme.shapes.large,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                "맞춤 팁 보기",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        (payload?.disclaimer?.takeIf(String::isNotBlank)
                            ?: "자가관리 참고용이며 실제 의료적 판단은 반드시 의료진과 상담해 주세요.")
                            .substringBefore("개인별 혈당 목표")
                            .trim(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate500,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showTips && payload != null) {
        CustomTipsDialog(
            payload = payload,
            onDismiss = {
                showTips = false
                onCustomTipsDismissed()
            },
            onNavigate = onNavigate
        )
    }
    if (showEvidenceOverview && payload != null) {
        EvidenceAndScoreDialog(
            payload = payload,
            reportTheme = theme,
            onDismiss = { showEvidenceOverview = false }
        )
    }
}

@Composable
private fun ReportHealthScoreHero(
    summary: String,
    healthScore: Int?,
    mascotRes: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    var animationStarted by remember(healthScore) { mutableStateOf(false) }
    LaunchedEffect(healthScore) {
        animationStarted = false
        delay(60)
        animationStarted = true
    }
    val animationProgress by animateFloatAsState(
        targetValue = if (animationStarted) 1f else 0f,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "건강 점수"
    )
    val animatedScore = healthScore?.let { (it * animationProgress).roundToInt() }

    Box(modifier = modifier) {
        Image(
            painter = painterResource(mascotRes),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.53f)
                .fillMaxHeight()
                .offset(x = (-6).dp),
            contentScale = ContentScale.Fit
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.50f)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = summary.withFlexibleKoreanLineBreaks(),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                color = Slate900,
                fontWeight = FontWeight.Black,
                lineHeight = 20.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Box(modifier = Modifier.size(152.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxSize(),
                    color = Color.White.copy(alpha = 0.82f),
                    strokeWidth = 11.dp,
                    trackColor = Color.Transparent
                )
                CircularProgressIndicator(
                    progress = { (animatedScore ?: 0) / 100f },
                    modifier = Modifier.fillMaxSize(),
                    color = accentColor,
                    strokeWidth = 11.dp,
                    trackColor = Color.Transparent
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "나의 건강 점수",
                        style = MaterialTheme.typography.labelMedium,
                        fontSize = 16.sp,
                        lineHeight = 18.sp,
                        color = Slate700,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(1.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            animatedScore?.toString() ?: "--",
                            style = MaterialTheme.typography.headlineLarge,
                            fontSize = 42.sp,
                            lineHeight = 44.sp,
                            color = if (animatedScore == null) Slate500 else Slate900,
                            fontWeight = FontWeight.Black
                        )
                        if (animatedScore != null) {
                            Text(
                                "/100",
                                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontSize = 17.sp,
                                color = Slate700,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportAdviceItems(
    advice: String,
    accentColor: Color
) {
    val items = remember(advice) {
        val parsedItems = advice
            .replace(Regex("[✓✔•]"), "")
            .split(Regex("\\n+"))
            .map { it.trim() }
            .filter(String::isNotBlank)

        val fallbackItems = listOf(
            "최근 혈당 기록과 측정 시점을 함께 살펴 현재의 관리 흐름을 확인했습니다.",
            "복약 여부와 식사 기록을 함께 살펴 혈당 변화의 흐름을 확인했습니다.",
            "수면과 스트레스 기록을 함께 살펴 현재 생활 리듬의 변화를 확인했습니다."
        )

        val limitedItems = parsedItems.take(COORDINATOR_ADVICE_ITEM_COUNT)

        (limitedItems + fallbackItems.drop(limitedItems.size))
            .take(COORDINATOR_ADVICE_ITEM_COUNT)
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 2.dp, end = 7.dp)
                        .size(15.dp),
                    tint = accentColor
                )
                Text(
                    text = item.withFlexibleKoreanLineBreaks(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 15.5.sp,
                    color = Slate800,
                    lineHeight = 20.sp,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ReportMetricCardsRow(
    premealMetric: MetricTrend?,
    postmealMetric: MetricTrend?,
    medicationRate: Int?
) {
    var animationStarted by remember(
        premealMetric?.value,
        postmealMetric?.value,
        medicationRate
    ) { mutableStateOf(false) }
    LaunchedEffect(premealMetric?.value, postmealMetric?.value, medicationRate) {
        animationStarted = false
        delay(60)
        animationStarted = true
    }
    val animationProgress by animateFloatAsState(
        targetValue = if (animationStarted) 1f else 0f,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "리포트 주요 수치"
    )

    fun MetricTrend?.animatedValue(): String? {
        val value = this?.value.normalizedMetricValue()
        return value?.toFloatOrNull()?.let { target ->
            (target * animationProgress).roundToInt().toString()
        } ?: value
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        ReportMetricValueCard(
            label = "평균 공복혈당",
            value = premealMetric.animatedValue(),
            unit = premealMetric?.unit.orEmpty(),
            modifier = Modifier.weight(1f)
        )
        ReportMetricValueCard(
            label = "평균 식후혈당",
            value = postmealMetric.animatedValue(),
            unit = postmealMetric?.unit.orEmpty(),
            modifier = Modifier.weight(1f)
        )
        ReportMetricValueCard(
            label = "복약 이행률",
            value = medicationRate?.let { (it * animationProgress).roundToInt().toString() },
            unit = "%",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ReportMetricValueCard(
    label: String,
    value: String?,
    unit: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxHeight()
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = Color.White.copy(alpha = 0.90f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 7.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = Slate700,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                lineHeight = 16.sp
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value ?: "--",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (value == null) Slate500 else Slate900,
                    fontWeight = FontWeight.Black
                )
                if (value != null && unit.isNotBlank()) {
                    Text(
                        unit,
                        modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate700,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun EvidenceAndScoreDialog(
    payload: ReportPayload,
    reportTheme: ReportTheme,
    onDismiss: () -> Unit
) {
    val keyEvidence = payload.evidence.take(3)
    val managementComponents = listOf(
        ReportScoreComponent.MEDICATION,
        ReportScoreComponent.SLEEP_STRESS,
        ReportScoreComponent.NUTRITION
    )
    val sourceEvidence = payload.evidence
        .filter { it.sourceDisplayTitle.isNotBlank() || it.sourceTitle.isNotBlank() }
        .distinctBy { "${it.sourceDisplayTitle.ifBlank { it.sourceTitle }}|${it.sourceUrl}" }
        .take(1)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.96f)
                    .shadow(
                        elevation = 6.dp,
                        shape = MaterialTheme.shapes.extraLarge,
                        spotColor = reportTheme.accentColor.copy(alpha = 0.12f)
                    ),
                shape = MaterialTheme.shapes.extraLarge,
                color = Color.Transparent,
                border = BorderStroke(1.dp, reportTheme.accentColor.copy(alpha = 0.22f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(reportTheme.backgroundBrush)
                        .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "판단 근거",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Slate900,
                            fontWeight = FontWeight.Black
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    payload.scoreBreakdown?.let { breakdown ->
                        CompactScoreOverview(breakdown, reportTheme.accentColor)
                        Spacer(modifier = Modifier.height(5.dp))
                    }

                    if (keyEvidence.isEmpty()) {
                        Text(
                            "비교할 수 있는 기록이나 참고 기준이 없습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate600
                        )
                    } else {
                        keyEvidence.forEachIndexed { index, evidence ->
                            CompactEvidenceCard(evidence, reportTheme.accentColor)
                            if (index != keyEvidence.lastIndex) Spacer(modifier = Modifier.height(5.dp))
                        }
                    }

                    if (keyEvidence.isNotEmpty()) Spacer(modifier = Modifier.height(5.dp))
                    managementComponents.forEachIndexed { index, component ->
                        CompactManagementSummaryCard(
                            component = component,
                            contribution = payload.scoreBreakdown?.components
                                ?.firstOrNull { it.component == component },
                            accentColor = reportTheme.accentColor
                        )
                        if (index != managementComponents.lastIndex) {
                            Spacer(modifier = Modifier.height(5.dp))
                        }
                    }

                    if (sourceEvidence.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(5.dp))
                        CompactSourceCard(sourceEvidence, reportTheme.accentColor)
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Text(
                        "일반적인 참고 기준과 입력 기록을 비교한 결과이며, 개인별 목표는 의료진과 상의해 주세요.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate500,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactScoreOverview(breakdown: ReportScoreBreakdown, accentColor: Color) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(EVIDENCE_OVERVIEW_CARD_HEIGHT)
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = accentColor.copy(alpha = 0.10f)
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "나의 건강 점수",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = Slate900,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        breakdown.total.toString(),
                        style = MaterialTheme.typography.headlineLarge,
                        color = accentColor,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        "/100",
                        modifier = Modifier.padding(start = 3.dp, bottom = 5.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = Slate700,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactEvidenceCard(evidence: ReportEvidence, accentColor: Color) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(EVIDENCE_OVERVIEW_CARD_HEIGHT)
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = accentColor.copy(alpha = 0.10f)
        ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    evidence.userFacingLabel(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = Slate900,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    "기준 ${evidence.referenceValue} ${evidence.unit}",
                    style = MaterialTheme.typography.labelLarge,
                    color = accentColor,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                evidence.averageValue.takeIf(String::isNotBlank)
                    ?.let { "내 평균 $it ${evidence.unit}" }
                    ?: evidence.recordCount.takeIf { it > 0 }
                        ?.let { "내 기록 ${it}건" }
                    ?: "비교할 기록이 부족합니다.",
                style = MaterialTheme.typography.bodySmall,
                color = Slate700,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactManagementSummaryCard(
    component: ReportScoreComponent,
    contribution: ReportScoreContribution?,
    accentColor: Color
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(EVIDENCE_OVERVIEW_CARD_HEIGHT)
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = accentColor.copy(alpha = 0.10f)
        ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    component.summaryLabel(),
                    style = MaterialTheme.typography.titleSmall,
                    color = Slate900,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    contribution?.recordCount
                        ?.takeIf { it > 0 }
                        ?.let { component.recordCountLabel(it) }
                        ?: "평가할 기록이 부족합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate700,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                contribution?.let { component.summaryValue(it.score) } ?: "기록 부족",
                style = MaterialTheme.typography.titleSmall,
                color = if (contribution != null) accentColor else Slate500,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun CompactSourceCard(sourceEvidence: List<ReportEvidence>, accentColor: Color) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(EVIDENCE_OVERVIEW_CARD_HEIGHT)
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = accentColor.copy(alpha = 0.10f)
        ),
        shape = MaterialTheme.shapes.large,
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            sourceEvidence.firstOrNull()?.let { evidence ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "참고자료",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = Slate900,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (evidence.sourceUrl.isNotBlank()) {
                        Text(
                            "원문 확인하기",
                            modifier = Modifier
                                .clickable { uriHandler.openUri(evidence.pageSpecificSourceUrl()) }
                                .padding(start = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = accentColor,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    evidence.compactSourceLine(),
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate700,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun ReportEvidence.compactSourceLine(): String {
    val title = sourceDisplayTitle
        .ifBlank { sourceTitle }
        .replace(Regex("\\s*\\(IDF\\)", RegexOption.IGNORE_CASE), "")
        .trim()
    if (title.isBlank()) return ""
    val displayPage = printedPage ?: sourcePage.takeIf { it > 0 }
    return displayPage?.let { "$title · ${it}쪽" } ?: title
}

private fun ReportScoreComponent.summaryLabel(): String = when (this) {
    ReportScoreComponent.GLUCOSE -> "혈당 기록"
    ReportScoreComponent.MEDICATION -> "복약 이행률"
    ReportScoreComponent.SLEEP_STRESS -> "수면·스트레스"
    ReportScoreComponent.NUTRITION -> "식사 기록"
}

private fun ReportScoreComponent.summaryValue(score: Int): String = when (this) {
    ReportScoreComponent.MEDICATION -> "$score%"
    else -> "${score}점"
}

private fun ReportScoreComponent.recordCountLabel(count: Int): String = when (this) {
    ReportScoreComponent.MEDICATION -> "복약 기록 ${count}건"
    ReportScoreComponent.SLEEP_STRESS -> "수면·스트레스 기록 ${count}건"
    ReportScoreComponent.NUTRITION -> "식사 기록 ${count}건"
    ReportScoreComponent.GLUCOSE -> "혈당 기록 ${count}건"
}

@Composable
private fun LegacyFullInsightCard(insight: ReportInsight, modifier: Modifier = Modifier, onNavigate: (com.example.data.ai.TipTarget) -> Unit = {}, onClose: () -> Unit = {}) {
    val payload = try {
        kotlinx.serialization.json.Json.decodeFromString(ReportPayload.serializer(), insight.actionPlan)
    } catch (e: Exception) {
        null
    }
    
    val parsedTone = try {
        insight.toneString?.let { ReportTone.valueOf(it) } ?: ReportTone.ENCOURAGE
    } catch(e: Exception) { ReportTone.ENCOURAGE }

    val theme = themeOf(payload?.tone ?: parsedTone)
    val mascotRes = when (payload?.tone ?: parsedTone) {
        com.example.data.ai.ReportTone.PRAISE -> R.drawable.img_dang_coach_best
        com.example.data.ai.ReportTone.ENCOURAGE -> R.drawable.img_dang_coach_cheer
        com.example.data.ai.ReportTone.WARN -> R.drawable.img_dang_coach_warning
        else -> R.drawable.img_dang_coach_normal
    }

    var showActionPlan by rememberSaveable(insight.id, insight.timestamp) { mutableStateOf(false) }
    var selectedEvidence by remember { mutableStateOf<ReportEvidence?>(null) }
    var titleHeight by remember(insight.title) { mutableStateOf(76.dp) }
    val density = LocalDensity.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val currentReferenceCatalog = remember(context) {
        runCatching { com.example.data.ai.ClinicalReferenceRepository.load(context) }.getOrNull()
    }

    val reportShape = MaterialTheme.shapes.extraLarge
    OutlinedCard(
        modifier = modifier
            .animateContentSize(),
        shape = reportShape,
        colors = CardDefaults.outlinedCardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, theme.accentColor.copy(alpha = 0.18f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.backgroundBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                // Header (Mascot + title on one row, summary below at full width)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        modifier = Modifier
                            .width(88.dp)
                            .height(titleHeight.coerceIn(64.dp, 112.dp)),
                        shape = MaterialTheme.shapes.large,
                        color = Color.White.copy(alpha = 0.82f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            theme.accentColor.copy(alpha = 0.16f)
                        )
                    ) {
                        Image(
                            painter = painterResource(id = mascotRes),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(MaterialTheme.shapes.large)
                                .padding(3.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = insight.title ?: "",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        color = theme.titleColor,
                        fontWeight = FontWeight.Black,
                        onTextLayout = { result ->
                            titleHeight = with(density) { result.size.height.toDp() }
                        }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = insight.summary ?: "",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Slate900,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Metrics Row
                if (payload != null && (payload.metric1 != null || payload.metric2 != null)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        payload.metric1?.let { metric ->
                            MetricCard(metric, accentColor = theme.accentColor, modifier = Modifier.weight(1f))
                        }
                        payload.metric2?.let { metric ->
                            MetricCard(metric, accentColor = theme.accentColor, modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (!payload?.interpretation.isNullOrBlank()) {
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.outlinedCardColors(containerColor = Color.White.copy(alpha = 0.92f)),
                        border = BorderStroke(1.dp, theme.accentColor.copy(alpha = 0.16f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("전문가 AI 종합 분석", style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.ExtraBold)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(payload?.interpretation.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Slate800)
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Coordinator's concise advice
                val coordinatorAdvice = payload?.coordinatorAdvice
                    ?.takeIf { it.isNotBlank() }
                    ?: insight.advice.takeIf { it.isNotBlank() }
                if (!coordinatorAdvice.isNullOrBlank()) {
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.outlinedCardColors(containerColor = Color.White.copy(alpha = 0.9f)),
                        border = BorderStroke(1.dp, theme.accentColor.copy(alpha = 0.2f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "당코치의 조언",
                                style = MaterialTheme.typography.titleMedium,
                                color = theme.accentColor,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = coordinatorAdvice,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Slate800
                            )
                        }
                    }
                } else {
                    Text(
                        text = insight.advice.takeIf { it.isNotBlank() } ?: "기록을 며칠 더 쌓으면 맞춤 조언을 드릴 수 있어요",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate500,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                insight.score?.coerceIn(0, 100)?.let { score ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("건강 점수", style = MaterialTheme.typography.labelLarge, color = Slate700, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(9.dp)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(Color.White.copy(alpha = 0.8f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(score / 100f)
                                    .background(theme.accentColor, MaterialTheme.shapes.extraSmall)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("${score}점", style = MaterialTheme.typography.titleSmall, color = theme.accentColor, fontWeight = FontWeight.Black)
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }

                if (!payload?.evidence.isNullOrEmpty()) {
                    Text("판정 근거와 출처", style = MaterialTheme.typography.titleMedium, color = Slate900, fontWeight = FontWeight.ExtraBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    payload?.evidence?.forEach { evidence ->
                        val currentEntry = currentReferenceCatalog?.entries?.firstOrNull { it.key == evidence.key }
                        val legacySource = currentReferenceCatalog?.source?.takeIf { currentEntry != null }
                        val sourceTitle = legacySource?.title ?: evidence.sourceTitle
                        val pdfPage = currentEntry?.page ?: evidence.sourcePage
                        val printedPage = currentEntry?.printedPage ?: evidence.printedPage
                        val sourceDetail = listOfNotNull(evidence.sourceSection, evidence.sourceTable)
                            .distinct()
                            .joinToString(" · ")
                        OutlinedCard(
                            onClick = { selectedEvidence = evidence },
                            colors = CardDefaults.outlinedCardColors(containerColor = Color.White.copy(alpha = 0.94f)),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, theme.accentColor.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .animateContentSize()
                        ) {
                            Column(modifier = Modifier.padding(13.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(evidence.userFacingLabel(), style = MaterialTheme.typography.labelLarge, color = Slate900, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("${evidence.referenceValue} ${evidence.unit}", style = MaterialTheme.typography.labelLarge, color = theme.accentColor, fontWeight = FontWeight.ExtraBold)
                                }
                                Spacer(modifier = Modifier.height(5.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.MenuBook, contentDescription = null, tint = Slate500, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        sourceDisplayLine(sourceTitle, pdfPage, printedPage),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Slate600,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Default.OpenInNew, contentDescription = "출처 열기", tint = theme.accentColor, modifier = Modifier.size(15.dp))
                                }
                                if (sourceDetail.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        sourceDetail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Slate500
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (payload != null && payload.tips.isNotEmpty()) {
                    Button(
                        onClick = { showActionPlan = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.accentColor),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Text(
                            "맞춤 팁 보기",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    (payload?.disclaimer?.takeIf { it.isNotBlank() }
                        ?: "자가관리 참고용이며 실제 의료적 판단은 반드시 의료진과 상담해 주세요.")
                        .substringBefore("개인별 혈당 목표")
                        .trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate500
                )
            }
        }
    }

    if (showActionPlan && payload != null) {
        CustomTipsDialog(payload, onDismiss = { showActionPlan = false }, onNavigate = onNavigate)
    }
    selectedEvidence?.let { evidence ->
        EvidenceDetailDialog(
            evidence = evidence,
            validation = payload?.validation,
            onOpenOriginal = {
                evidence.pageSpecificSourceUrl()?.let(uriHandler::openUri)
            },
            onDismiss = { selectedEvidence = null }
        )
    }
}

@Composable
private fun EvidenceDetailDialog(
    evidence: ReportEvidence,
    validation: ReportValidation?,
    onOpenOriginal: () -> Unit,
    onDismiss: () -> Unit
) {
    var showNumberVerification by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.96f)
                    .shadow(
                        elevation = 6.dp,
                        shape = MaterialTheme.shapes.extraLarge,
                        spotColor = AppleBlue.copy(alpha = 0.1f)
                    ),
                shape = MaterialTheme.shapes.extraLarge,
                color = Color.White
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val detailTitle = when {
                            evidence.label.contains("공복") || evidence.userFacingLabel().contains("공복") -> "나의 공복혈당"
                            evidence.label.contains("식후") || evidence.userFacingLabel().contains("식후") -> "나의 식후혈당"
                            else -> "나의 " + evidence.userFacingLabel()
                        }
                        Text(detailTitle, style = MaterialTheme.typography.headlineSmall, color = Slate900, fontWeight = FontWeight.Black)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 6.dp,
                            shape = MaterialTheme.shapes.large,
                            spotColor = AppleBlue.copy(alpha = 0.1f)
                        ),
                    shape = MaterialTheme.shapes.large,
                    color = Color(0xFFEAF4FF),
                    border = BorderStroke(1.dp, Color(0xFFB7DAFF))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val comparisonText = if (evidence.evidenceType == ReportEvidenceType.TARGET_COMPARISON) {
                            "${evidence.targetRangeDescription()} ${evidence.referenceValue} ${evidence.unit}과 비교하면\n" +
                                "양호 ${evidence.withinTargetCount}건, " +
                                "높음 ${evidence.aboveTargetCount}건, " +
                                "낮음 ${evidence.belowTargetCount}건입니다."
                        } else {
                            evidence.comparisonSummary.ifBlank {
                                "${evidence.userFacingLabel()} ${evidence.referenceValue} ${evidence.unit} 기준을 적용했습니다."
                            }
                        }
                        Text(
                            comparisonText.withFlexibleKoreanLineBreaks(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Slate900,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 24.sp,
                            textAlign = TextAlign.Justify
                        )
                        if (evidence.recordCount > 0) {
                            Spacer(modifier = Modifier.height(12.dp))
                            val avgLabel = when {
                                evidence.label.contains("공복") || evidence.userFacingLabel().contains("공복") -> "나의 평균 공복혈당"
                                evidence.label.contains("식후") || evidence.userFacingLabel().contains("식후") -> "나의 평균 식후혈당"
                                else -> "나의 평균 혈당"
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EvidenceSummaryChip("내 기록", "${evidence.recordCount}건", Modifier.weight(1f))
                                if (evidence.averageValue.isNotBlank()) {
                                    EvidenceSummaryChip(avgLabel, "${evidence.averageValue} ${evidence.unit}", Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                EvidenceSectionTitle("어떤 기준을 사용했나요?")
                EvidenceInformationCard(Icons.Default.Person, "적용 대상", evidence.targetPopulation.ifBlank { "제2형 당뇨병 성인" })
                EvidenceInformationCard(
                    Icons.Default.Schedule,
                    "측정 조건",
                    evidence.measurementContext.ifBlank { evidence.userFacingLabel() }.measurementContextDisplayText()
                )
                EvidenceInformationCard(
                    Icons.Default.Rule,
                    "판단 기준",
                    "${evidence.targetRangeDescription()} ${evidence.referenceValue} ${evidence.unit}을 기준으로 적용"
                )
                if (evidence.individualizationNotice.isNotBlank()) {
                    EvidenceInformationCard(
                        Icons.Default.MedicalServices,
                        "개인별 목표 안내",
                        "2형 당뇨병 성인의 일반적인 목표 혈당과의 비교이며, 정확한 개인별 목표 혈당은 의료진과 상의해야 합니다."
                    )
                }

                validation?.let { result ->
                    EvidenceSectionTitle("수치 검증")
                    val passed = result.status == ReportValidationStatus.PASSED
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 6.dp,
                                shape = MaterialTheme.shapes.large,
                                spotColor = AppleBlue.copy(alpha = 0.1f)
                            ),
                        shape = MaterialTheme.shapes.large,
                        color = if (passed) Color(0xFFECF9F1) else Color(0xFFFFF3E8),
                        border = BorderStroke(1.dp, if (passed) Color(0xFFA9E7C1) else Color(0xFFFFC98D))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (passed) Icons.Default.VerifiedUser else Icons.Default.ReportProblem,
                                    contentDescription = null,
                                    tint = if (passed) Color(0xFF16A05D) else Color(0xFFDC7A00),
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    if (passed) "수치 검증 완료" else "확인이 필요한 수치 제외",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Slate900,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                (if (passed) {
                                        "리포트가 입력 기록 및 참고자료와 일치하는지 확인했습니다."
                                    } else {
                                        "입력 기록이나 참고 기준과 맞지 않는 수치는 리포트에서 제외했습니다."
                                    }).withFlexibleKoreanLineBreaks(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Slate700,
                                lineHeight = 22.sp,
                                textAlign = TextAlign.Justify
                            )
                        }
                    }
                    if (result.verifiedNumbers.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { showNumberVerification = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("확인 내역 보기", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                EvidenceSectionTitle("참고자료")
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 6.dp,
                            shape = MaterialTheme.shapes.large,
                            spotColor = AppleBlue.copy(alpha = 0.1f)
                        ),
                    shape = MaterialTheme.shapes.large,
                    color = Color(0xFFF7F9FC),
                    border = BorderStroke(1.dp, Color(0xFFE0E6EF))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val sourceTitle = evidence.sourceDisplayTitle.ifBlank { evidence.sourceTitle }
                        evidence.conditionSourcePage?.let { page ->
                            EvidenceSourceLocation(
                                sourceTitle = sourceTitle,
                                page = page,
                                printedPage = evidence.conditionPrintedPage,
                                detail = evidence.conditionSourceSection.orEmpty()
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        EvidenceSourceLocation(
                            sourceTitle = sourceTitle,
                            page = evidence.sourcePage,
                            printedPage = evidence.printedPage,
                            metadata = listOfNotNull(evidence.sourcePublisher, evidence.publishedYear?.toString()).joinToString(" · "),
                            detail = listOfNotNull(evidence.sourceSection, evidence.sourceTable).joinToString(" · ")
                        )
                    }
                }

                if (evidence.sourceUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(onClick = onOpenOriginal, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.large) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("원문 확인하기", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text("이 내용은 앱에 저장된 조사 자료와 사용자 기록을 연결한 자가관리 참고 정보이며, 개인별 목표는 의료진과 상의해 주세요.", style = MaterialTheme.typography.labelSmall, color = Slate500, lineHeight = 18.sp)
                }
                }
            }
        }
    }

    if (showNumberVerification && validation != null) {
        NumberVerificationDialog(validation, onDismiss = { showNumberVerification = false })
    }
}

@Composable
private fun EvidenceSummaryChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.shadow(
            elevation = 6.dp,
            shape = MaterialTheme.shapes.medium,
            spotColor = AppleBlue.copy(alpha = 0.1f)
        ),
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Slate600, fontWeight = FontWeight.Bold)
            Text(value, style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun EvidenceInformationCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, containerColor: Color = Color(0xFFF7F9FC)) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = MaterialTheme.shapes.large,
        color = containerColor
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Color(0xFF087FEB), modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                body.withFlexibleKoreanLineBreaks(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = Slate700,
                lineHeight = 22.sp,
                textAlign = TextAlign.Justify
            )
        }
    }
}

@Composable
private fun EvidenceSourceLocation(
    sourceTitle: String,
    page: Int,
    printedPage: Int?,
    detail: String,
    metadata: String = ""
) {
    val sourceDescription = listOf(metadata, detail)
        .filter(String::isNotBlank)
        .joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
    ) {
        Text(
            sourceDisplayLine(sourceTitle, page, printedPage),
            style = MaterialTheme.typography.titleSmall,
            color = Slate900,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false
        )
        if (sourceDescription.isNotBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                sourceDescription.withFlexibleKoreanLineBreaks(),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall.copy(
                    lineBreak = LineBreak.Paragraph,
                    hyphens = Hyphens.Auto
                ),
                color = Slate600,
                lineHeight = 19.sp,
                textAlign = TextAlign.Justify
            )
        }
    }
}

private fun ReportEvidence.userFacingLabel(): String = when (label) {
    "제2형 성인 공복혈당 일반 목표" -> "성인 권장 공복혈당"
    "제2형 성인 식전혈당 일반 목표" -> "성인 권장 식전혈당"
    "제2형 성인 식후 2시간 선호 목표" -> "성인 권장 식후 2시간 혈당"
    "제2형 성인 식후 2시간 허용 목표" -> "성인 식후 2시간 허용 혈당"
    else -> label
}

private fun ReportEvidence.targetRangeDescription(): String = when {
    evidenceType == ReportEvidenceType.SAFETY_CHECK -> "저혈당 판단 기준"
    label.contains("식후 2시간") && label.contains("허용") -> "허용 혈당 범위"
    else -> "권장 혈당 범위"
}

private fun String.measurementContextDisplayText(): String = when (this) {
    "식사 시작 후 2시간 자가혈당" -> "식사 후 2시간 뒤 혈당"
    "공복 자가혈당" -> "공복 혈당"
    else -> this
}

private fun ReportEvidence.sourceDisplayLine(): String = sourceDisplayLine(
    sourceTitle = sourceDisplayTitle.ifBlank { sourceTitle },
    page = sourcePage,
    printedPage = printedPage
)

private fun sourceDisplayLine(sourceTitle: String, page: Int, printedPage: Int?): String {
    val displayPage = printedPage ?: page.takeIf { it > 0 }
    val displayTitle = sourceTitle
        .replace("(IDF)", "")
        .replace("  ", " ")
        .trim()
    return if (displayPage != null) "$displayTitle · ${displayPage}쪽" else displayTitle
}

@Composable
private fun EvidenceSectionTitle(title: String) {
    Spacer(modifier = Modifier.height(20.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = Slate900, fontWeight = FontWeight.ExtraBold)
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun NumberVerificationDialog(validation: ReportValidation, onDismiss: () -> Unit) {
    val verifiedNumbers = remember(validation.verifiedNumbers) {
        validation.verifiedNumbers
            .map { number ->
                number.copy(matches = number.matches.filterNot { it.label == "생활 기록 수" })
            }
            .filter { it.matches.isNotEmpty() }
            .groupConditionSpecificBloodGlucoseRanges()
            .sortedBy { it.verificationDisplayOrder() }
    }
    var revealedCount by remember(verifiedNumbers) { mutableIntStateOf(0) }
    val progress by animateFloatAsState(
        targetValue = if (verifiedNumbers.isEmpty()) 1f else revealedCount.toFloat() / verifiedNumbers.size,
        label = "숫자 검증 진행률"
    )
    val verificationComplete = revealedCount >= verifiedNumbers.size
    val progressSectionHeight by animateDpAsState(
        targetValue = if (verificationComplete) 0.dp else 50.dp,
        animationSpec = tween(durationMillis = 240),
        label = "검증 진행 영역 높이"
    )

    LaunchedEffect(verifiedNumbers) {
        revealedCount = 0
        verifiedNumbers.indices.forEach { index ->
            delay(170)
            revealedCount = index + 1
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.96f),
                shape = MaterialTheme.shapes.extraLarge,
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFDDE5EF))
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.padding(start = 20.dp, top = 18.dp, end = 8.dp), verticalAlignment = Alignment.Top) {
                    Text("검증 과정 확인", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Slate900, fontWeight = FontWeight.Black)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(
                                elevation = 6.dp,
                                shape = MaterialTheme.shapes.large,
                                spotColor = AppleBlue.copy(alpha = 0.1f)
                            ),
                        shape = MaterialTheme.shapes.large,
                        color = Color(0xFFECF9F1),
                        border = BorderStroke(1.dp, Color(0xFFA9E7C1))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = Color(0xFF16A05D), modifier = Modifier.size(26.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text("수치 검증", style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        "수치를 입력 기록 및 참고자료와 대조합니다.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Slate600,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            if (progressSectionHeight > 0.dp) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(progressSectionHeight)
                                        .clipToBounds()
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Spacer(modifier = Modifier.height(14.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(MaterialTheme.shapes.extraSmall)
                                                .background(Color.White)
                                        ) {
                                            if (progress > 0f) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxHeight()
                                                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                                                        .background(Color(0xFF16A05D), MaterialTheme.shapes.extraSmall)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            "${revealedCount}/${verifiedNumbers.size} 확인 중",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color(0xFF13834D),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    verifiedNumbers.forEachIndexed { index, number ->
                        AnimatedVisibility(visible = index < revealedCount) {
                            Column {
                                VerifiedNumberCard(number)
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                    }

                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).heightIn(min = 54.dp),
                    shape = MaterialTheme.shapes.large
                ) {
                    Text(
                        "확인",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun VerifiedNumberCard(number: ReportNumericVerification) {
    val display = number.toVerificationDisplay()
    var expanded by remember(number.value, number.matches) { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "ArrowRotation"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = MaterialTheme.shapes.large,
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .clickable { expanded = !expanded },
        shape = MaterialTheme.shapes.large,
        color = Color(0xFFF7F9FC),
        border = BorderStroke(1.dp, Color(0xFFE0E6EF))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.medium, color = Color(0xFFE4F7EC)) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF16A05D), modifier = Modifier.padding(9.dp).size(23.dp))
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(display.description, style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.ExtraBold)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(display.value, style = MaterialTheme.typography.titleLarge, color = Slate900, fontWeight = FontWeight.Black)
                }
                Text("일치", style = MaterialTheme.typography.labelLarge, color = Color(0xFF16A05D), fontWeight = FontWeight.ExtraBold)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (expanded) "접기" else "펼치기",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate600,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "상세 내용 접기" else "상세 내용 펼치기",
                    tint = Slate600,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(arrowRotation)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(animationSpec = tween(220)) + expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    expandFrom = Alignment.Top
                ),
                exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    shrinkTowards = Alignment.Top
                )
            ) {
                Column {
                    Spacer(modifier = Modifier.height(8.dp))
                    number.matches.forEachIndexed { index, match ->
                        if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = Color(0xFFE7ECF3))
                        NumberMatchRow(match)
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberMatchRow(match: ReportNumberMatch) {
    val sourceColor = when (match.sourceType) {
        ReportNumberSourceType.USER_RECORD -> Color(0xFF0A72D8)
        ReportNumberSourceType.APP_CALCULATION -> Color(0xFF6D56C9)
        ReportNumberSourceType.REFERENCE_JSON -> Color(0xFF13834D)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(match.label, style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(2.dp))
        Text(match.verificationDetail(), style = MaterialTheme.typography.bodySmall, color = Slate600, lineHeight = 19.sp)
        match.sourcePage?.let { page ->
            Spacer(modifier = Modifier.height(3.dp))
            Text("원문 PDF ${page}쪽", style = MaterialTheme.typography.labelMedium, color = sourceColor, fontWeight = FontWeight.Bold)
        }
    }
}

internal data class VerificationNumberDisplay(
    val value: String,
    val description: String
)

private data class ReferenceRangeCandidate(
    val match: ReportNumberMatch,
    val lowerText: String,
    val upperText: String,
    val lowerValue: Double,
    val upperValue: Double
)

private data class ReferenceRangeKey(
    val measurementCondition: String,
    val lowerValue: Double,
    val upperValue: Double
)

internal fun List<ReportNumericVerification>.groupConditionSpecificBloodGlucoseRanges(): List<ReportNumericVerification> {
    val rangePattern = Regex("(\\d+(?:\\.\\d+)?)\\s*[-–—]\\s*(\\d+(?:\\.\\d+)?)\\s*mg/dL", RegexOption.IGNORE_CASE)
    val rangeCandidates = asSequence()
        .flatMap { it.matches.asSequence() }
        .filter { it.sourceType == ReportNumberSourceType.REFERENCE_JSON }
        .mapNotNull { match ->
            val range = rangePattern.find(match.detail) ?: return@mapNotNull null
            val lowerValue = range.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val upperValue = range.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
            ReferenceRangeCandidate(
                match = match,
                lowerText = range.groupValues[1],
                upperText = range.groupValues[2],
                lowerValue = lowerValue,
                upperValue = upperValue
            )
        }
        .distinct()
        .toList()
    if (rangeCandidates.isEmpty()) return this

    val groupedRanges = rangeCandidates.groupBy { candidate ->
        ReferenceRangeKey(
            measurementCondition = candidate.match.referenceRangeConditionKey(),
            lowerValue = candidate.lowerValue,
            upperValue = candidate.upperValue
        )
    }
    val groupedMatches = rangeCandidates.mapTo(mutableSetOf()) { it.match }
    val remaining = mapNotNull { number ->
        val remainingMatches = number.matches.filterNot { it in groupedMatches }
        number.copy(matches = remainingMatches).takeIf { remainingMatches.isNotEmpty() }
    }
    val ranges = groupedRanges.values.map { candidates ->
        val first = candidates.first()
        ReportNumericVerification(
            value = "${first.lowerText}-${first.upperText}",
            occurrenceCount = 1,
            matches = candidates.map { it.match }.distinct()
        )
    }
    return remaining + ranges
}

private fun ReportNumberMatch.referenceRangeConditionKey(): String = when {
    label.contains("식후 2시간") && label.contains("허용") -> "postmeal-2h-acceptable"
    label.contains("식후 2시간") -> "postmeal-2h-recommended"
    label.contains("공복") || label.contains("식전") -> "fasting-premeal-recommended"
    else -> "other:$label"
}

private fun ReportNumberMatch.referenceRangeDescription(): String = when {
    label.contains("식후 2시간") && label.contains("허용") -> "식후 2시간 허용 혈당 범위"
    label.contains("식후 2시간") -> "식후 2시간 권장 혈당 범위"
    label.contains("공복") || label.contains("식전") -> "공복·식전 권장 혈당 범위"
    else -> "권장 혈당 범위"
}

private fun ReportNumericVerification.verificationDisplayOrder(): Int = when {
    matches.any {
        it.sourceType != ReportNumberSourceType.REFERENCE_JSON &&
            (it.label.contains("공복") || it.label.contains("식전"))
    } -> 0
    matches.any {
        it.sourceType != ReportNumberSourceType.REFERENCE_JSON && it.label.contains("식후")
    } -> 1
    matches.any {
        it.sourceType == ReportNumberSourceType.REFERENCE_JSON &&
            (it.label.contains("공복") || it.label.contains("식전"))
    } -> 2
    matches.any {
        it.sourceType == ReportNumberSourceType.REFERENCE_JSON &&
            it.label.contains("식후 2시간") && !it.label.contains("허용")
    } -> 3
    matches.any {
        it.sourceType == ReportNumberSourceType.REFERENCE_JSON &&
            it.label.contains("식후 2시간") && it.label.contains("허용")
    } -> 4
    matches.any {
        it.sourceType == ReportNumberSourceType.REFERENCE_JSON || it.label.contains("진료지침")
    } -> 5
    matches.any { it.label == "물 섭취" } -> 6
    matches.any { it.label == "스트레스" } -> 7
    matches.any { it.label == "기분" } -> 8
    else -> 9
}

private fun ReportNumberMatch.verificationDetail(): String =
    if (label in setOf("물 섭취", "스트레스", "기분")) {
        detail.substringBefore(" · 입력 단위")
    } else {
        detail
    }

internal fun ReportNumericVerification.toVerificationDisplay(): VerificationNumberDisplay {
    val primaryMatch = matches.firstOrNull()
        ?: return VerificationNumberDisplay(value = value, description = "확인된 수치")
    val label = primaryMatch.label
    val detail = primaryMatch.detail

    val unit = when {
        detail.contains("mg/dL", ignoreCase = true) -> "mg/dL"
        label == "운동 시간" -> "분"
        label == "수면 시간" -> "시간"
        label == "물 섭취" -> "컵"
        label in setOf("스트레스", "기분", "피로") -> "/5"
        label == "분석 기간" -> "일"
        label.endsWith("기록 수") || label == "복약 완료 수" -> "건"
        label == "건강 점수" -> "점"
        label == "측정 조건" -> "시간"
        else -> ""
    }
    val valueWithUnit = when (unit) {
        "mg/dL" -> "$value mg/dL"
        else -> "$value$unit"
    }
    val description = when {
        primaryMatch.sourceType == ReportNumberSourceType.REFERENCE_JSON -> primaryMatch.referenceRangeDescription()
        label == "공복 기록" -> "공복혈당"
        label.endsWith(" 기록") && detail.contains("mg/dL", ignoreCase = true) ->
            "${label.removeSuffix(" 기록")} 혈당"
        label == "측정 조건" -> "식후 혈당 측정 시점"
        else -> label
    }

    return VerificationNumberDisplay(value = valueWithUnit, description = description)
}

@Composable
fun MetricCard(metric: MetricTrend, accentColor: Color, modifier: Modifier = Modifier) {
    val displayValue = metric.value.normalizedMetricValue()
    OutlinedCard(
        modifier = modifier
            .animateContentSize(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.14f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = metric.label,
                style = MaterialTheme.typography.labelMedium,
                color = Slate500,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = displayValue ?: "--",
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (displayValue == null) Slate500 else Slate900,
                    fontWeight = FontWeight.Black
                )
                if (displayValue != null && metric.unit.isNotBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = metric.unit,
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate700,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (displayValue != null && metric.direction != null) {
                    val isGood = (metric.direction == TrendDirection.UP && metric.isGoodWhenUp) || (metric.direction == TrendDirection.DOWN && !metric.isGoodWhenUp)
                    val color = if (isGood) com.example.ui.screens.report.AppleBlue else com.example.ui.screens.report.AppleRed
                    val icon = if (metric.direction == TrendDirection.UP) Icons.Default.TrendingUp else Icons.Default.TrendingDown
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(20.dp).padding(bottom = 4.dp)
                    )
                }
            }
        }
    }
}

private fun String?.normalizedMetricValue(): String? = this
    ?.trim()
    ?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
