package com.example.ui.screens.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.AppleGreen
import com.example.ui.theme.AppleRed
import com.example.ui.theme.Slate100
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Slate700
import com.example.ui.theme.Slate900
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

private val BookNavy = Color(0xFF0B1F3A)
private val BookBlue = Color(0xFF1769E0)
private val BookGold = Color(0xFFD6AC45)
private val Paper = Color(0xFFFFFDF8)
private val PaperEdge = Color(0xFFE8E1D3)

private sealed interface GroundedBookPage {
    data object Cover : GroundedBookPage
    data object DataQuality : GroundedBookPage
    data class AgentReview(val startIndex: Int) : GroundedBookPage
    data class AgentConflict(val index: Int) : GroundedBookPage
    data class Action(val index: Int, val action: GroundedActionUiModel) : GroundedBookPage
    data class Evidence(val index: Int, val evidence: GroundedEvidenceUiModel) : GroundedBookPage
    data object DoctorBrief : GroundedBookPage
    data object Integrity : GroundedBookPage
}

private data class InkSegment(val text: String, val active: Boolean) {
    fun rendered(): String = text + if (active) "▌" else ""
}

private class PageRevealCursor(private val visibleCharacters: Int) {
    private var consumed = 0

    fun next(value: String): InkSegment {
        val visible = (visibleCharacters - consumed).coerceIn(0, value.length)
        val active = visibleCharacters >= consumed && visibleCharacters < consumed + value.length
        consumed += value.length
        return InkSegment(value.take(visible), active)
    }
}

private fun pageWritingText(page: GroundedBookPage, report: GroundedReportUiModel): String = when (page) {
    GroundedBookPage.Cover -> report.headline + report.summary
    GroundedBookPage.DataQuality -> buildString {
        report.dataQuality?.let { quality ->
            append("데이터 품질 ${quality.score}점")
            append(quality.missingItems.joinToString())
            append(quality.followUpQuestions.joinToString())
        }
    }
    is GroundedBookPage.AgentReview -> buildString {
        report.claims.drop(page.startIndex).take(2).forEach { claim ->
            append(claim.statement)
            append(claim.evidenceLabels.joinToString())
            append(claim.missingData.joinToString())
        }
    }
    is GroundedBookPage.AgentConflict -> report.conflicts.getOrNull(page.index)?.let { it.topic + it.resolution }.orEmpty()
    is GroundedBookPage.Action -> buildString {
        append(page.action.title)
        append(page.action.description)
        append(page.action.reason)
        if (page.index == report.actions.lastIndex && report.missingRecordTypes.isNotEmpty()) {
            append("${report.missingRecordTypes.joinToString("·")} 기록을 추가하면 비교 가능한 패턴이 늘어납니다.")
        }
    }
    is GroundedBookPage.Evidence -> buildString {
        append(page.evidence.valueText)
        append(page.evidence.interpretation)
        append(page.evidence.sourceDocument)
        append(evidenceSourceDetail(page.evidence))
    }
    GroundedBookPage.DoctorBrief -> report.doctorQuestions.joinToString("")
    GroundedBookPage.Integrity -> integrityNumbers(report) + INTEGRITY_DISCLAIMER
}

private fun evidenceSourceDetail(evidence: GroundedEvidenceUiModel): String =
    if (evidence.sourceType == EvidenceSourceType.GUIDELINE) {
        listOfNotNull(evidence.sourcePage?.let { "p.$it" } ?: "페이지 연동 대기", evidence.sourceSection).joinToString(" · ")
    } else {
        "사용자 입력 원본에서 직접 계산"
    }

private fun integrityNumbers(report: GroundedReportUiModel): String = buildString {
    if (report.checkedNumbers.isNotEmpty()) append(report.checkedNumbers.joinToString(" · "))
    if (report.blockedNumbers.isNotEmpty()) append("차단: ${report.blockedNumbers.joinToString(", ")}")
    if (report.blockedGroundingLinks.isNotEmpty()) append("차단 연결: ${report.blockedGroundingLinks.joinToString(", ")}")
}

private const val INTEGRITY_DISCLAIMER =
    "본 리포트는 사용자 기록과 명시된 참고 자료를 기반으로 한 건강관리 정보이며 의료진의 진단이나 치료를 대신하지 않습니다."

@Composable
fun GroundedReportBookResult(
    report: GroundedReportUiModel,
    onDismiss: () -> Unit,
    animateWriting: Boolean = false
) {
    val context = LocalContext.current
    val pages = remember(report) {
        buildList {
            add(GroundedBookPage.Cover)
            if (report.dataQuality != null) add(GroundedBookPage.DataQuality)
            report.claims.indices.step(2).forEach { startIndex ->
                add(GroundedBookPage.AgentReview(startIndex))
            }
            report.conflicts.indices.forEach { index ->
                add(GroundedBookPage.AgentConflict(index))
            }
            report.actions.forEachIndexed { index, action -> add(GroundedBookPage.Action(index, action)) }
            report.evidence.forEachIndexed { index, evidence -> add(GroundedBookPage.Evidence(index, evidence)) }
            add(GroundedBookPage.DoctorBrief)
            add(GroundedBookPage.Integrity)
        }
    }
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    var writingPage by remember(report.generatedAt, animateWriting) { mutableIntStateOf(0) }
    var revealedCharacters by remember(report.generatedAt, animateWriting) {
        mutableIntStateOf(if (animateWriting) 0 else Int.MAX_VALUE)
    }
    var writingComplete by remember(report.generatedAt, animateWriting) { mutableStateOf(!animateWriting) }
    var skipWriting by remember(report.generatedAt, animateWriting) { mutableStateOf(false) }

    LaunchedEffect(report.generatedAt, animateWriting, skipWriting, pages.size) {
        if (!animateWriting || skipWriting) {
            revealedCharacters = Int.MAX_VALUE
            writingComplete = true
            return@LaunchedEffect
        }

        writingComplete = false
        pagerState.scrollToPage(0)
        pages.indices.forEach { pageIndex ->
            writingPage = pageIndex
            revealedCharacters = 0
            val totalCharacters = pageWritingText(pages[pageIndex], report).length
            while (revealedCharacters < totalCharacters) {
                revealedCharacters += 1
                delay(12L)
            }
            delay(if (pageIndex == pages.lastIndex) 550L else 760L)
            if (pageIndex < pages.lastIndex) {
                pagerState.animateScrollToPage(
                    page = pageIndex + 1,
                    animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing)
                )
                delay(180L)
            }
        }
        writingComplete = true
        revealedCharacters = Int.MAX_VALUE
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF3F5F9))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(38.dp).background(BookNavy, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Insights, contentDescription = null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("당연 인사이트", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Slate900)
                Text("${report.periodDays}일 건강 리포트", fontSize = 11.sp, color = Slate500)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "닫기", tint = Slate700)
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp, vertical = 8.dp),
            pageSpacing = 14.dp,
            beyondViewportPageCount = 1,
            userScrollEnabled = writingComplete
        ) { pageIndex ->
            val signedOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
            val pageOffset = signedOffset.absoluteValue.coerceIn(0f, 1f)
            val page = pages[pageIndex]
            val pageCharacters = pageWritingText(page, report).length.coerceAtLeast(1)
            val visibleCharacters = when {
                !animateWriting || writingComplete || pageIndex < writingPage -> Int.MAX_VALUE
                pageIndex == writingPage -> revealedCharacters
                else -> 0
            }
            val isPageWriting = animateWriting && !writingComplete && pageIndex == writingPage
            BookPaper(
                pageNumber = pageIndex + 1,
                totalPages = pages.size,
                isWriting = isPageWriting,
                writingProgress = (revealedCharacters.toFloat() / pageCharacters).coerceIn(0f, 1f),
                modifier = Modifier.graphicsLayer {
                    rotationY = signedOffset.coerceIn(-1f, 1f) * 48f
                    alpha = 0.68f + (1f - pageOffset) * 0.32f
                    scaleX = 0.94f + (1f - pageOffset) * 0.06f
                    scaleY = 0.96f + (1f - pageOffset) * 0.04f
                    transformOrigin = TransformOrigin(if (signedOffset > 0f) 1f else 0f, 0.5f)
                    cameraDistance = 22f * density
                }
            ) {
                when (page) {
                    GroundedBookPage.Cover -> BookCover(report, visibleCharacters)
                    GroundedBookPage.DataQuality -> BookDataQualityPage(report, visibleCharacters)
                    is GroundedBookPage.AgentReview -> BookAgentReviewPage(
                        report = report,
                        startIndex = page.startIndex,
                        visibleCharacters = visibleCharacters
                    )
                    is GroundedBookPage.AgentConflict -> BookAgentConflictPage(
                        conflict = report.conflicts[page.index],
                        visibleCharacters = visibleCharacters
                    )
                    is GroundedBookPage.Action -> BookActionPage(
                        report = report,
                        index = page.index,
                        action = page.action,
                        visibleCharacters = visibleCharacters
                    )
                    is GroundedBookPage.Evidence -> BookEvidencePage(
                        report = report,
                        index = page.index,
                        evidence = page.evidence,
                        visibleCharacters = visibleCharacters
                    )
                    GroundedBookPage.DoctorBrief -> BookDoctorPage(
                        report = report,
                        visibleCharacters = visibleCharacters,
                        onCopy = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("당연 진료 준비 요약", report.doctorBriefText))
                            Toast.makeText(context, "진료 준비 요약을 복사했습니다.", Toast.LENGTH_SHORT).show()
                        }
                    )
                    GroundedBookPage.Integrity -> BookIntegrityPage(report, visibleCharacters)
                }
            }
        }

        BookNavigation(
            currentPage = pagerState.currentPage,
            totalPages = pages.size,
            isWriting = animateWriting && !writingComplete,
            onSkip = { skipWriting = true },
            onPrevious = {
                if (pagerState.currentPage > 0) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                }
            },
            onNext = {
                if (pagerState.currentPage < pages.lastIndex) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                }
            }
        )
    }
}

@Composable
private fun BookPaper(
    pageNumber: Int,
    totalPages: Int,
    isWriting: Boolean,
    writingProgress: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxSize().shadow(12.dp, RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, PaperEdge),
        colors = CardDefaults.cardColors(containerColor = Paper),
        elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp)) {
                content()
            }

        }
    }
}

@Composable
private fun WritingPenIndicator(progress: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "writingPen")
    val bob by transition.animateFloat(
        initialValue = -2f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(420), repeatMode = RepeatMode.Reverse),
        label = "writingPenBob"
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                translationX = progress * 18f * density
                translationY = bob * density
                rotationZ = -16f
            }
            .background(Paper, RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Edit, contentDescription = null, tint = BookGold, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        Text("검증 문장 필기 중", color = BookNavy, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun BookCover(report: GroundedReportUiModel, visibleCharacters: Int) {
    val writer = PageRevealCursor(visibleCharacters)
    val headline = writer.next(report.headline)
    val summary = writer.next(report.summary)
    val generatedAt = remember(report) {
        java.text.SimpleDateFormat("yyyy.MM.dd HH:mm", java.util.Locale.KOREA)
            .format(java.util.Date(report.generatedAt))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(bottom = 22.dp)
            .background(Brush.verticalGradient(listOf(BookNavy, Color(0xFF123C70))), RoundedCornerShape(18.dp))
            .padding(24.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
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
            Spacer(Modifier.weight(0.7f))
            Text("당연 인사이트", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(9.dp))
            Text(headline.rendered(), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black, lineHeight = 33.sp, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(14.dp))
            Text(summary.rendered(), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Serif)
            Spacer(Modifier.weight(1f))
            HorizontalDivider(color = Color.White.copy(alpha = 0.16f))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                BookMeta("분석 기간", "최근 ${report.periodDays}일")
                BookMeta("원본 기록", "${report.totalRecordCount}건")
                BookMeta("발행 시각", generatedAt.substring(5))
            }
            Spacer(Modifier.height(22.dp))
            Text(
                "옆으로 넘겨 맞춤 행동과 근거를 확인하세요  →",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun BookDataQualityPage(report: GroundedReportUiModel, visibleCharacters: Int) {
    val quality = report.dataQuality ?: return
    val writer = PageRevealCursor(visibleCharacters)
    val missing = writer.next(
        if (quality.missingItems.isEmpty()) "핵심 기록 항목이 충분히 확보됐습니다."
        else "보강 권장: ${quality.missingItems.joinToString(" · ")}"
    )
    val questions = quality.followUpQuestions.map(writer::next)
    BookChapter("INPUT READINESS", "분석 데이터 품질", "AI 해석 전 기록 충분성 확인")
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(70.dp).background(
                if (quality.sufficient) AppleGreen.copy(alpha = 0.12f) else Color(0xFFFFF2DE),
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Text("${quality.score}", color = if (quality.sufficient) AppleGreen else Color(0xFFD77A00), fontSize = 25.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(15.dp))
        Column {
            Text(if (quality.sufficient) "분석에 충분한 기록" else "제한적으로 해석 가능한 기록", color = BookNavy, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Text("충분하지 않은 영역은 확정 표현에서 제외합니다.", color = Slate600, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, PaperEdge),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BookQualityMetric("혈당", quality.glucoseCount, "건")
            BookQualityMetric("복약", quality.medicationCount, "건")
            BookQualityMetric("수면", quality.sleepCount, "일")
            BookQualityMetric("스트레스", quality.stressCount, "일")
        }
    }
    Spacer(Modifier.height(16.dp))
    Text(missing.rendered(), color = if (quality.missingItems.isEmpty()) AppleGreen else Slate700, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
    questions.take(2).forEachIndexed { index, question ->
        Spacer(Modifier.height(8.dp))
        Text("${index + 1}. ${question.rendered()}", color = Slate600, fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Serif)
    }
}

@Composable
private fun BookQualityMetric(label: String, count: Int, unit: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = Slate700, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text("$count$unit", color = BookNavy, fontSize = 13.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(10.dp))
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = if (count >= 3) AppleGreen else Slate400,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun BookAgentReviewPage(
    report: GroundedReportUiModel,
    startIndex: Int,
    visibleCharacters: Int
) {
    val writer = PageRevealCursor(visibleCharacters)
    val visibleClaims = report.claims.drop(startIndex).take(2)
    val statements = visibleClaims.map { writer.next(it.statement) }
    val sourceLines = visibleClaims.map { claim ->
        writer.next(
            buildString {
                append("사용 기록 ${claim.recordCount}건")
                if (claim.evidenceLabels.isNotEmpty()) append(" · 근거 ${claim.evidenceLabels.joinToString()}")
                if (claim.missingData.isNotEmpty()) append(" · 부족 ${claim.missingData.joinToString()}")
            }
        )
    }
    val endIndex = (startIndex + visibleClaims.size).coerceAtMost(report.claims.size)
    BookChapter(
        "MULTI-AGENT REVIEW",
        "전문가 교차 검토",
        "전문가 의견 ${startIndex + 1}–$endIndex / ${report.claims.size}"
    )
    Spacer(Modifier.height(16.dp))
    visibleClaims.forEachIndexed { index, claim ->
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 9.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (claim.isConsensus) AppleGreen.copy(alpha = 0.3f) else PaperEdge),
            colors = CardDefaults.cardColors(containerColor = if (claim.isConsensus) Color(0xFFF5FBF7) else Color.White)
        ) {
            Column(Modifier.padding(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(claim.domainLabel, color = BookBlue, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.weight(1f))
                    Text(if (claim.isConsensus) "전문가 합의" else claim.certaintyLabel, color = if (claim.isConsensus) AppleGreen else Slate500, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                Text(statements[index].rendered(), color = Slate900, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                Spacer(Modifier.height(5.dp))
                Text(sourceLines[index].rendered(), color = Slate500, fontSize = 10.sp, lineHeight = 15.sp, fontFamily = FontFamily.Serif)
            }
        }
    }
}

@Composable
private fun BookAgentConflictPage(
    conflict: GroundedConflictUiModel,
    visibleCharacters: Int
) {
    val writer = PageRevealCursor(visibleCharacters)
    val topic = writer.next(conflict.topic)
    val resolution = writer.next(conflict.resolution)
    BookChapter("COORDINATOR REVIEW", "해석 차이 공개", "통합 코디네이터 교차 검토")
    Spacer(Modifier.height(24.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Color(0xFFF1C66D)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E9))
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Flag, contentDescription = null, tint = Color(0xFFD77A00), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Text("전문가 관점 차이", color = Color(0xFFD77A00), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(18.dp))
            Text(topic.rendered(), color = BookNavy, fontSize = 21.sp, lineHeight = 29.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Color(0xFFEBD9B5))
            Spacer(Modifier.height(16.dp))
            Text("코디네이터 정리", color = Slate500, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(7.dp))
            Text(resolution.rendered(), color = Slate700, fontSize = 14.sp, lineHeight = 22.sp, fontFamily = FontFamily.Serif)
            if (conflict.claimIds.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Text(
                    "검토한 주장 ${conflict.claimIds.joinToString(" · ")}",
                    color = Slate500,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Serif
                )
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    Text(
        "서로 다른 관점을 숨기지 않고 분리해 표시합니다. 최종 판단은 기록의 충분성과 연결된 근거를 함께 확인하세요.",
        color = Slate600,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontFamily = FontFamily.Serif
    )
}

@Composable
private fun BookActionPage(
    report: GroundedReportUiModel,
    index: Int,
    action: GroundedActionUiModel,
    visibleCharacters: Int
) {
    val writer = PageRevealCursor(visibleCharacters)
    val title = writer.next(action.title)
    val description = writer.next(action.description)
    val reason = writer.next(action.reason)
    val missingRecordMessage = if (index == report.actions.lastIndex && report.missingRecordTypes.isNotEmpty()) {
        "${report.missingRecordTypes.joinToString("·")} 기록을 추가하면 비교 가능한 패턴이 늘어납니다."
    } else {
        ""
    }
    val missingRecords = writer.next(missingRecordMessage)
    BookChapter("NEXT BEST ACTION", "이번 주 우선 행동", "${index + 1}번째 맞춤 행동")
    Spacer(Modifier.height(22.dp))
    val accent = if (action.isPriority) AppleRed else BookBlue
    Box(
        modifier = Modifier.size(44.dp).background(accent.copy(alpha = 0.1f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text((index + 1).toString().padStart(2, '0'), color = accent, fontWeight = FontWeight.Black)
    }
    Spacer(Modifier.height(18.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(action.timeframe, modifier = Modifier.background(Slate100, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 11.sp, color = Slate700, fontWeight = FontWeight.Bold)
        if (action.isPriority) {
            Spacer(Modifier.width(8.dp))
            Text("우선 확인", color = AppleRed, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text(title.rendered(), fontSize = 23.sp, lineHeight = 31.sp, fontWeight = FontWeight.Black, color = BookNavy, fontFamily = FontFamily.Serif)
    Spacer(Modifier.height(16.dp))
    Text(description.rendered(), fontSize = 15.sp, lineHeight = 23.sp, color = Slate700, fontFamily = FontFamily.Serif)
    Spacer(Modifier.height(18.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.18f)),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.055f))
    ) {
        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Flag, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
            Column {
                Text("왜 필요한가요?", color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(4.dp))
                Text(reason.rendered(), color = Slate700, fontSize = 13.sp, lineHeight = 19.sp, fontFamily = FontFamily.Serif)
            }
        }
    }
    if (index == report.actions.lastIndex && report.missingRecordTypes.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text("다음 리포트 정확도 +", fontSize = 11.sp, color = BookBlue, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(5.dp))
        Text(missingRecords.rendered(), fontSize = 12.sp, lineHeight = 18.sp, color = Slate600, fontFamily = FontFamily.Serif)
    }
}

@Composable
private fun BookEvidencePage(
    report: GroundedReportUiModel,
    index: Int,
    evidence: GroundedEvidenceUiModel,
    visibleCharacters: Int
) {
    val writer = PageRevealCursor(visibleCharacters)
    val valueText = writer.next(evidence.valueText)
    val interpretation = writer.next(evidence.interpretation)
    val sourceDocument = writer.next(evidence.sourceDocument)
    val sourceDetail = writer.next(evidenceSourceDetail(evidence))
    val isGuideline = evidence.sourceType == EvidenceSourceType.GUIDELINE
    val sourceColor = if (isGuideline) BookBlue else Color(0xFF14835B)
    val statusColor = when (evidence.status) {
        EvidenceStatus.ATTENTION -> AppleRed
        EvidenceStatus.REVIEW -> Color(0xFFE28B18)
        EvidenceStatus.GOOD -> AppleGreen
        EvidenceStatus.NEUTRAL -> Slate600
    }
    BookChapter("CLINICAL INSIGHTS", "핵심 지표 분석", "${index + 1} / ${report.evidence.size}")
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(evidence.title, modifier = Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Black, color = Slate900)
        Text(evidence.statusLabel, modifier = Modifier.background(statusColor.copy(alpha = 0.1f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 7.dp), color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
    }
    Spacer(Modifier.height(18.dp))
    Text(valueText.rendered(), fontSize = 38.sp, fontWeight = FontWeight.Black, color = BookNavy, fontFamily = FontFamily.Serif)
    Spacer(Modifier.height(16.dp))
    Text(interpretation.rendered(), fontSize = 15.sp, color = Slate700, lineHeight = 23.sp, fontFamily = FontFamily.Serif)
    Spacer(Modifier.height(20.dp))
    HorizontalDivider(color = PaperEdge)
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.Top) {
        Box(modifier = Modifier.size(42.dp).background(sourceColor.copy(alpha = 0.09f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Description, contentDescription = null, tint = sourceColor, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(sourceDocument.rendered(), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold, color = Slate900, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(5.dp))
            Text(
                sourceDetail.rendered(),
                fontSize = 12.sp,
                color = Slate600,
                fontFamily = FontFamily.Serif
            )
        }
    }
}

@Composable
private fun BookDoctorPage(
    report: GroundedReportUiModel,
    visibleCharacters: Int,
    onCopy: () -> Unit
) {
    val writer = PageRevealCursor(visibleCharacters)
    val questions = report.doctorQuestions.map(writer::next)
    val pageComplete = visibleCharacters >= pageWritingText(GroundedBookPage.DoctorBrief, report).length
    BookChapter("CARE VISIT PREP", "진료 준비 30초 요약", "")
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(44.dp).background(AppleBlue.copy(alpha = 0.1f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.QuestionAnswer, contentDescription = null, tint = AppleBlue, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text("의료진에게 확인할 질문", fontSize = 17.sp, fontWeight = FontWeight.Black, color = Slate900)
    }
    Spacer(Modifier.height(18.dp))
    report.doctorQuestions.forEachIndexed { index, _ ->
        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
            Box(modifier = Modifier.size(25.dp).background(AppleBlue, CircleShape), contentAlignment = Alignment.Center) {
                Text("${index + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(10.dp))
            Text(questions[index].rendered(), modifier = Modifier.weight(1f), fontSize = 14.sp, color = Slate700, lineHeight = 21.sp, fontFamily = FontFamily.Serif)
        }
    }
    Spacer(Modifier.height(18.dp))
    Button(
        onClick = onCopy,
        enabled = pageComplete,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(containerColor = BookNavy)
    ) {
        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text("진료용 요약 복사", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
    }
    Spacer(Modifier.height(26.dp))
}

@Composable
private fun BookIntegrityPage(report: GroundedReportUiModel, visibleCharacters: Int) {
    val writer = PageRevealCursor(visibleCharacters)
    val checkedNumbers = writer.next(
        if (report.checkedNumbers.isNotEmpty()) report.checkedNumbers.joinToString(" · ") else ""
    )
    val blockedNumbers = writer.next(
        if (report.blockedNumbers.isNotEmpty()) "차단: ${report.blockedNumbers.joinToString(", ")}" else ""
    )
    val blockedGrounding = writer.next(
        if (report.blockedGroundingLinks.isNotEmpty()) "차단 연결: ${report.blockedGroundingLinks.joinToString(", ")}" else ""
    )
    val disclaimer = writer.next(INTEGRITY_DISCLAIMER)
    BookChapter("METHODOLOGY", "검증 및 출처", "")
    Spacer(Modifier.height(18.dp))
    BookMethod("01", "전문가 병렬 분석", "내분비·영양·심리/수면 Gemini를 각각 1회 호출")
    BookMethod("02", "코디네이터 종합", "세 전문가 결과를 전용 Gemini가 1회 종합")
    BookMethod("03", "주장·출처 검증", "총 4회 출력의 숫자와 기록 ID·근거 ID를 재대조")
    Spacer(Modifier.height(16.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(1.dp, AppleGreen.copy(alpha = 0.3f)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF4FBF7))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = AppleGreen, modifier = Modifier.size(25.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("결과 무결성 검증", fontSize = 16.sp, fontWeight = FontWeight.Black, color = Slate900)
                    Text("원본과 다른 숫자·출처 연결은 결과에서 차단", fontSize = 11.sp, color = Slate600)
                }
            }
            Spacer(Modifier.height(13.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AppleGreen, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                    Text("일치한 숫자 ${report.checkedNumbers.size}개", color = Slate700, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            if (report.checkedNumbers.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Text(checkedNumbers.rendered(), fontSize = 11.sp, color = Slate600, lineHeight = 17.sp, fontFamily = FontFamily.Serif)
            }
            if (report.blockedNumbers.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Text(blockedNumbers.rendered(), fontSize = 11.sp, color = AppleRed, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
            }
            Spacer(Modifier.height(7.dp))
            Text("검증된 근거 연결 ${report.claims.size}개", color = Slate700, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (report.blockedGroundingLinks.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Text(blockedGrounding.rendered(), fontSize = 11.sp, color = AppleRed, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Text(
        disclaimer.rendered(),
        modifier = Modifier.fillMaxWidth().padding(bottom = 26.dp),
        textAlign = TextAlign.Center,
        color = Slate500,
        fontSize = 10.sp,
        lineHeight = 16.sp,
        fontFamily = FontFamily.Serif
    )
}

@Composable
private fun BookChapter(eyebrow: String, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(title, modifier = Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Black, color = Slate900)
        if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 9.sp, color = Slate500, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(12.dp))
    HorizontalDivider(color = PaperEdge)
}

@Composable
private fun BookMethod(index: String, title: String, description: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(index, modifier = Modifier.width(34.dp), fontSize = 12.sp, color = BookBlue, fontWeight = FontWeight.Black)
        Column {
            Text(title, fontSize = 14.sp, color = Slate900, fontWeight = FontWeight.ExtraBold)
            Text(description, fontSize = 11.sp, color = Slate600, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun BookMeta(label: String, value: String) {
    Column {
        Text(label, fontSize = 9.sp, color = Color.White.copy(alpha = 0.55f), fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        Text(value, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun BookNavigation(
    currentPage: Int,
    totalPages: Int,
    isWriting: Boolean,
    onSkip: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrevious, enabled = !isWriting && currentPage > 0) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "이전 페이지", tint = if (!isWriting && currentPage > 0) BookNavy else Slate400)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(totalPages.coerceAtMost(9)) { index ->
                    val selected = if (totalPages <= 9) index == currentPage else index == (currentPage * 9 / totalPages).coerceAtMost(8)
                    Box(Modifier.size(if (selected) 8.dp else 5.dp).background(if (selected) BookNavy else Slate400.copy(alpha = 0.45f), CircleShape))
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                if (isWriting) "${currentPage + 1} / $totalPages · 리포트 작성 중" else "${currentPage + 1} / $totalPages",
                fontSize = 10.sp,
                color = if (isWriting) BookBlue else Slate500,
                fontWeight = FontWeight.Bold
            )
        }
        if (isWriting) {
            TextButton(onClick = onSkip) {
                Text("건너뛰기", color = BookBlue, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        } else {
            IconButton(onClick = onNext, enabled = currentPage < totalPages - 1) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "다음 페이지", tint = if (currentPage < totalPages - 1) BookNavy else Slate400)
            }
        }
    }
}
