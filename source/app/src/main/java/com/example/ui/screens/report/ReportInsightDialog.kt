package com.example.ui.screens.report

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.AgentFinding
import com.example.data.ai.HealthLevel
import com.example.data.ai.ImprovementTip
import com.example.data.ai.ReportDomain
import com.example.data.ai.ReportPayload
import com.example.data.ai.ReportScoreComponent
import com.example.data.ai.TipIconKey
import com.example.data.ai.TipTarget
import com.example.data.ai.onePerSpecialist
import com.example.data.ai.resolvedIconKey
import com.example.data.ai.toNaturalTipWording
import com.example.data.ai.withDistinctResolvedIcons
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Slate700
import com.example.ui.theme.Slate900

/**
 * 리포트의 세 전문가 결과와 실행 팁을 한 화면에서 연결해 보여준다.
 * 전문가 이미지는 고정이며 실천 팁 이미지만 Gemini가 허용 목록 안에서 선택한다.
 */
@Composable
fun CustomTipsDialog(
    payload: ReportPayload,
    onDismiss: () -> Unit,
    onNavigate: (TipTarget) -> Unit = {}
) {
    val tips = payload.tips.onePerSpecialist().withDistinctResolvedIcons()
    val reportTheme = themeOf(payload.tone)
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
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .fillMaxHeight(0.96f)
                        .clickable(onClick = {}),
                    shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                    border = BorderStroke(1.dp, reportTheme.accentColor.copy(alpha = 0.20f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(reportTheme.backgroundBrush)
                    ) {
                        val compact = maxHeight < 760.dp
                        val sectionGap = if (compact) 8.dp else 10.dp
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(
                                    start = 16.dp,
                                    top = if (compact) 10.dp else 12.dp,
                                    end = 16.dp,
                                    bottom = 16.dp
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (compact) 176.dp else 198.dp)
                            ) {
                                BundledIcon(
                                    drawableRes = R.drawable.ic_dang_coach_greeting_clean,
                                    contentDescription = "인사하는 당코치",
                                    size = if (compact) 176.dp else 198.dp,
                                    imageScale = 1.22f,
                                    clipImage = false,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = if (compact) 11.dp else 13.dp)
                                )
                            }
                            Text(
                                text = "오늘의 맞춤 팁",
                                color = Slate900,
                                fontSize = if (compact) 22.sp else 25.sp,
                                lineHeight = if (compact) 26.sp else 30.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "더 건강한 내일을 위한 3가지 행동!",
                                modifier = Modifier.padding(top = if (compact) 1.dp else 3.dp),
                                color = Slate700,
                                fontSize = if (compact) 14.sp else 16.sp,
                                lineHeight = if (compact) 18.sp else 21.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(sectionGap))
                            SpecialistSummaryRow(
                                payload = payload,
                                accentColor = reportTheme.accentColor,
                                compact = compact
                            )
                            Spacer(Modifier.height(sectionGap))
                            Text(
                                text = "나의 실천 목표",
                                modifier = Modifier.fillMaxWidth(),
                                color = Slate900,
                                fontSize = if (compact) 19.sp else 22.sp,
                                lineHeight = if (compact) 23.sp else 27.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(Modifier.height(sectionGap))

                            if (tips.isEmpty()) {
                                EmptyTipsCard(modifier = Modifier.weight(1f))
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                                ) {
                                    tips.forEach { tip ->
                                        val target = tip.deepLink ?: when (tip.domain) {
                                            ReportDomain.ENDOCRINE -> TipTarget.GLUCOSE_RECORD
                                            ReportDomain.NUTRITION -> TipTarget.MEAL_RECORD
                                            ReportDomain.SLEEP_PSYCH -> TipTarget.LIFESTYLE_RECORD
                                        }
                                        TipGoalCard(
                                            tip = tip,
                                            accentColor = reportTheme.accentColor,
                                            compact = compact,
                                            modifier = Modifier.weight(1f),
                                            onNavigate = { onNavigate(target) }
                                        )
                                    }
                                }
                            }
                        }
                        TipsTopBar(
                            onDismiss = onDismiss,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 18.dp)
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun TipsTopBar(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onDismiss,
        modifier = modifier.size(44.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "닫기",
            modifier = Modifier.size(28.dp),
            tint = Slate900
        )
    }
}

@Composable
private fun SpecialistSummaryRow(payload: ReportPayload, accentColor: Color, compact: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        listOf(
            ReportDomain.ENDOCRINE,
            ReportDomain.NUTRITION,
            ReportDomain.SLEEP_PSYCH
        ).forEach { domain ->
            SpecialistSummaryCard(
                domain = domain,
                finding = payload.findings.firstOrNull { it.domain == domain },
                score = payload.scoreFor(domain),
                accentColor = accentColor,
                compact = compact,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SpecialistSummaryCard(
    domain: ReportDomain,
    finding: AgentFinding?,
    score: Int?,
    accentColor: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val progressPercent = score ?: finding?.level.toProgress()
    Card(
        modifier = modifier
            .height(if (compact) 126.dp else 148.dp)
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(18.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = 7.dp,
                    vertical = if (compact) 4.dp else 7.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = domain.shortLabel(),
                color = Slate900,
                fontSize = if (compact) 12.sp else 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            BundledIcon(
                drawableRes = domain.iconRes(),
                contentDescription = "${domain.shortLabel()} 전문가",
                size = if (compact) 44.dp else 52.dp,
                imageScale = domain.iconScale(),
                clipImage = false,
                modifier = Modifier.padding(vertical = if (compact) 0.dp else 2.dp)
            )
            Text(
                text = domain.summaryTitle(finding?.level),
                color = Slate900,
                fontSize = if (compact) 10.5.sp else 12.5.sp,
                lineHeight = if (compact) 13.5.sp else 15.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 5.dp else 7.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFFE9EEF2))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressPercent.coerceIn(0, 100) / 100f)
                        .fillMaxHeight()
                        .background(accentColor)
                )
            }
            Spacer(Modifier.height(if (compact) 1.dp else 3.dp))
            Text(
                text = domain.metricLabel(score),
                color = if (finding?.level == HealthLevel.RISK) Color(0xFFC85A55) else Slate600,
                fontSize = if (compact) 10.sp else 11.5.sp,
                lineHeight = if (compact) 12.5.sp else 14.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Clip
            )
        }
    }
}

@Composable
private fun TipGoalCard(
    tip: ImprovementTip,
    accentColor: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onNavigate: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val cardScale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        label = "tip-card-press"
    )
    Card(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer(scaleX = cardScale, scaleY = cardScale)
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(18.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val resolvedIcon = tip.resolvedIconKey()
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BundledIcon(
                    drawableRes = resolvedIcon.iconRes(),
                    contentDescription = resolvedIcon.accessibilityLabel(),
                    size = if (compact) 64.dp else 76.dp,
                    imageScale = 1.44f,
                    clipImage = false,
                    modifier = Modifier.padding(start = if (compact) 7.dp else 10.dp)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(
                            horizontal = if (compact) 6.dp else 9.dp,
                            vertical = if (compact) 3.dp else 6.dp
                        ),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = tip.action,
                        color = Slate900,
                        fontSize = if (compact) 15.sp else 17.sp,
                        lineHeight = if (compact) 18.sp else 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = if (compact) 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(if (compact) 1.dp else 2.dp))
                    Text(
                        text = tip.reason.toNaturalTipWording(),
                        color = Slate700,
                        fontSize = if (compact) 13.sp else 14.5.sp,
                        lineHeight = if (compact) 15.5.sp else 17.5.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(if (compact) 46.dp else 54.dp)
                    .fillMaxHeight()
                    .background(accentColor.copy(alpha = 0.78f))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onNavigate
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "${tip.action} 화면으로 이동",
                    tint = Color.White,
                    modifier = Modifier.size(if (compact) 28.dp else 34.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyTipsCard(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color.Black.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("맞춤 팁을 준비하고 있어요", color = Slate900, fontWeight = FontWeight.Bold)
            Text(
                "기록을 조금 더 쌓으면 세 전문가의 실천 목표를 확인할 수 있습니다.",
                modifier = Modifier.padding(top = 6.dp),
                color = Slate500,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun ReportPayload.scoreFor(domain: ReportDomain): Int? {
    val component = when (domain) {
        ReportDomain.ENDOCRINE -> ReportScoreComponent.GLUCOSE
        ReportDomain.NUTRITION -> ReportScoreComponent.NUTRITION
        ReportDomain.SLEEP_PSYCH -> ReportScoreComponent.SLEEP_STRESS
    }
    return scoreBreakdown?.components?.firstOrNull { it.component == component }?.score
}

private fun HealthLevel?.toProgress(): Int = when (this) {
    HealthLevel.GOOD -> 88
    HealthLevel.WATCH -> 62
    HealthLevel.RISK -> 34
    HealthLevel.INSUFFICIENT_DATA, null -> 18
}

private fun ReportDomain.shortLabel(): String = when (this) {
    ReportDomain.ENDOCRINE -> "내분비"
    ReportDomain.NUTRITION -> "영양사"
    ReportDomain.SLEEP_PSYCH -> "수면/심리"
}

private fun ReportDomain.summaryTitle(level: HealthLevel?): String = when (this) {
    ReportDomain.ENDOCRINE -> if (level == HealthLevel.GOOD) "혈당 관리 양호" else "혈당 조절 필요"
    ReportDomain.NUTRITION -> if (level == HealthLevel.GOOD) "균형 잡힌 식단" else "식사 균형 점검"
    ReportDomain.SLEEP_PSYCH -> if (level == HealthLevel.GOOD) "수면 리듬 양호" else "수면 코칭 필요"
}

private fun ReportDomain.metricLabel(score: Int?): String {
    val metric = when (this) {
        ReportDomain.ENDOCRINE -> "목표 달성률"
        ReportDomain.NUTRITION -> "식사 균형"
        ReportDomain.SLEEP_PSYCH -> "수면 효율"
    }
    return "$metric\n${score?.coerceIn(0, 100)?.let { "$it%" } ?: "--"}"
}

@DrawableRes
private fun ReportDomain.iconRes(): Int = when (this) {
    ReportDomain.ENDOCRINE -> R.drawable.ic_domain_endocrine
    ReportDomain.NUTRITION -> R.drawable.ic_domain_nutrition
    ReportDomain.SLEEP_PSYCH -> R.drawable.ic_domain_sleep_psych
}

private fun ReportDomain.iconScale(): Float = when (this) {
    ReportDomain.ENDOCRINE -> 1.08f
    ReportDomain.NUTRITION -> 1.02f
    ReportDomain.SLEEP_PSYCH -> 1.06f
}

@Composable
private fun BundledIcon(
    @DrawableRes drawableRes: Int,
    contentDescription: String,
    size: Dp,
    imageScale: Float,
    clipImage: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = if (clipImage) {
            modifier
                .size(size)
                .clip(RoundedCornerShape(14.dp))
        } else {
            modifier.size(size)
        },
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = imageScale, scaleY = imageScale),
            contentScale = ContentScale.Fit
        )
    }
}

@DrawableRes
private fun TipIconKey.iconRes(): Int = when (this) {
    TipIconKey.RECORD_KEEPING -> R.drawable.ic_tip_record_keeping
    TipIconKey.JOURNALING -> R.drawable.ic_tip_journaling
    TipIconKey.MEDITATION -> R.drawable.ic_tip_meditation
    TipIconKey.GLUCOSE_CHECK -> R.drawable.ic_tip_glucose_check
    TipIconKey.STRETCHING -> R.drawable.ic_tip_stretching
    TipIconKey.SLEEP_ENVIRONMENT -> R.drawable.ic_tip_sleep_environment
    TipIconKey.REDUCE_SMARTPHONE -> R.drawable.ic_tip_reduce_smartphone
    TipIconKey.BALANCED_MEAL -> R.drawable.ic_tip_balanced_meal
    TipIconKey.HYDRATION -> R.drawable.ic_tip_hydration
    TipIconKey.REGULAR_MEDICATION -> R.drawable.ic_tip_regular_medication
    TipIconKey.LIGHT_WALK -> R.drawable.ic_tip_light_walk
    TipIconKey.FOOT_CARE -> R.drawable.ic_tip_foot_care
}

private fun TipIconKey.accessibilityLabel(): String = when (this) {
    TipIconKey.RECORD_KEEPING -> "기록 유지"
    TipIconKey.JOURNALING -> "일기 쓰기"
    TipIconKey.MEDITATION -> "명상"
    TipIconKey.GLUCOSE_CHECK -> "혈당 측정"
    TipIconKey.STRETCHING -> "스트레칭"
    TipIconKey.SLEEP_ENVIRONMENT -> "수면 환경 개선"
    TipIconKey.REDUCE_SMARTPHONE -> "스마트폰 사용 줄이기"
    TipIconKey.BALANCED_MEAL -> "균형 잡힌 식사"
    TipIconKey.HYDRATION -> "충분한 수분 섭취"
    TipIconKey.REGULAR_MEDICATION -> "규칙적인 복약"
    TipIconKey.LIGHT_WALK -> "가벼운 산책"
    TipIconKey.FOOT_CARE -> "발 관리"
}
