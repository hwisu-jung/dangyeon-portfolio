package com.example.ui.screens.report

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.graphics.Color
import com.example.data.local.entity.ReportInsight
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportArchiveScreen(
    viewModel: ReportArchiveViewModel = viewModel(factory = ReportArchiveViewModel.Factory),
    onNavigateBack: () -> Unit,
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var period by rememberSaveable { mutableStateOf(ArchivePeriod.WEEK) }
    val now by rememberArchiveNow()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        "건강 리포트 서재",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Slate900
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "뒤로가기", tint = Slate900)
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
            )
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        ReportArchiveContent(state, period, now, { period = it }, onNavigate,
            Modifier.padding(innerPadding))
    }
}

@Composable
private fun rememberArchiveNow(): State<java.time.ZonedDateTime> {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    return produceState(java.time.ZonedDateTime.now(), owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                value = java.time.ZonedDateTime.now()
                val next = value.toLocalDate().plusDays(1).atStartOfDay(value.zone)
                kotlinx.coroutines.delay(java.time.Duration.between(value, next).toMillis().coerceAtLeast(1))
            }
        }
    }
}

@Composable
internal fun ReportArchiveContent(
    state: ArchiveLoadState,
    period: ArchivePeriod,
    now: java.time.ZonedDateTime,
    onPeriodChange: (ArchivePeriod) -> Unit,
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val grouped = remember(state, period, now) {
        archiveGroups((state as? ArchiveLoadState.Loaded)?.insights.orEmpty(), period, now)
    }
    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = period.ordinal, containerColor = BackgroundColor, contentColor = AppleBlue) {
            ArchivePeriod.entries.forEach { tab ->
                Tab(selected = period == tab, onClick = { onPeriodChange(tab) },
                    selectedContentColor = AppleBlue,
                    unselectedContentColor = Slate500,
                    text = { Text(tab.label) })
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when {
                state is ArchiveLoadState.Loading -> items(3) { ReportArchiveSkeleton() }
                grouped.isEmpty() -> item { ArchiveEmptyShelf() }
                else -> grouped.forEach { (date, reports) ->
                    item(key = "date:$date") { ArchiveDateDivider(date.toString()) }
                    items(reports, key = { it.id }) { insight ->
                        ArchiveInsightCard(insight, onNavigate, archiveListStyle = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveDateDivider(date: String) {
    val formattedDate = remember(date) {
        runCatching {
            val parsed = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).parse(date)
            java.text.SimpleDateFormat("yyyy년 M월 d일", java.util.Locale.KOREA).format(parsed!!)
        }.getOrDefault(date)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            formattedDate,
            color = Slate900,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.width(12.dp))
        HorizontalDivider(modifier = Modifier.weight(1f), color = Slate100)
    }
}

@Composable
private fun ArchiveEmptyShelf() {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().height(210.dp),
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, AppleBlue.copy(alpha = 0.14f)),
        colors = CardDefaults.outlinedCardColors(containerColor = Color.White)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(58.dp).background(Color(0xFFEAF2FF), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Description, contentDescription = null, tint = AppleBlue, modifier = Modifier.size(29.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "아직 저장된 리포트가 없어요",
                color = Slate900,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "건강 리포트를 생성하면\n이곳에서 다시 확인할 수 있습니다.",
                color = Slate500,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun ArchiveInsightCard(
    insight: ReportInsight,
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {},
    matchMedicationCardStyle: Boolean = false,
    archiveListStyle: Boolean = false
) {
    var expanded by rememberSaveable(insight.id, insight.timestamp) { mutableStateOf(false) }
    var reopenCustomTips by rememberSaveable(insight.id, insight.timestamp) { mutableStateOf(false) }

    val groundedReport = remember(insight.type, insight.actionPlan) {
        if (!insight.type.startsWith("GROUNDED_REPORT_")) {
            null
        } else {
            runCatching {
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(
                    GroundedReportUiModel.serializer(),
                    insight.actionPlan
                )
            }.getOrNull()
        }
    }

    if (expanded && groundedReport != null) {
        GroundedReportExperience(
            phase = GroundedReportPhase.SUCCESS,
            report = groundedReport,
            errorMessage = null,
            onDismiss = { expanded = false },
            onRetry = {},
            animateWriting = false
        )
    } else if (expanded) {
        FullInsightDialog(
            insight = insight,
            onNavigate = { target ->
                reopenCustomTips = true
                onNavigate(target)
            },
            reopenCustomTips = reopenCustomTips,
            onCustomTipsDismissed = { reopenCustomTips = false },
            onDismiss = {
                reopenCustomTips = false
                expanded = false
            }
        )
    }

    if (archiveListStyle) {
        ReportArchiveListCard(insight, onClick = { expanded = true })
        return
    }

    val issuedAt = remember(insight.timestamp) {
        java.text.SimpleDateFormat("MM.dd HH:mm", java.util.Locale.KOREA)
            .format(java.util.Date(insight.timestamp))
    }
    val reportTone = remember(insight.toneString) {
        runCatching { insight.toneString?.let { com.example.data.ai.ReportTone.valueOf(it) } }
            .getOrNull() ?: com.example.data.ai.ReportTone.ENCOURAGE
    }
    val reportTheme = themeOf(reportTone)

    val cardShape = RoundedCornerShape(if (matchMedicationCardStyle) 14.dp else 16.dp)
    val cardShadow = if (matchMedicationCardStyle) {
        Modifier.shadow(
            elevation = 6.dp,
            shape = cardShape,
            spotColor = AppleBlue.copy(alpha = 0.1f)
        )
    } else {
        Modifier.shadow(
            elevation = 8.dp,
            shape = cardShape,
            spotColor = Color.Black.copy(alpha = 0.05f),
            ambientColor = Color.Black.copy(alpha = 0.02f)
        )
    }
    val cardBackground = if (matchMedicationCardStyle) {
        Modifier.background(Color.White, cardShape)
    } else {
        Modifier.background(
            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                when (reportTone) {
                    com.example.data.ai.ReportTone.PRAISE -> listOf(Color(0xFFE0F7FA), Color(0xFFB2EBF2))
                    com.example.data.ai.ReportTone.WARN -> listOf(Color(0xFFFFEBEE), Color(0xFFFFCDD2))
                    else -> listOf(Color(0xFFE3F2FD), Color(0xFFBBDEFB))
                }
            ),
            shape = cardShape
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(cardShadow)
            .then(cardBackground)
            .clickable { expanded = true }
            .padding(18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = insight.title,
                color = Slate900,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(
                color = if (matchMedicationCardStyle) Slate100 else reportTheme.accentColor.copy(alpha = 0.15f)
            )
            Spacer(Modifier.height(10.dp))

            Text(
                text = "${insight.periodDays}일 리포트 $issuedAt",
                color = Slate600,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
