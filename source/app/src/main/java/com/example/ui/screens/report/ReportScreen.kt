package com.example.ui.screens.report

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import com.example.data.ai.ReportProgress
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material3.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.Download
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.util.DateUtils
import com.example.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

import com.example.data.local.entity.ReportInsight

data class ReportUiState(
    val period: Int = 7, // 7 or 30 days
    val medicationAdherence: Int = 0,
    val glucoseRecordCount: Int = 0,
    val lifestyleRecordCount: Int = 0,
    val avgSleepHours: Float = 0f,
    val avgStressLevel: Float = 0f,
    val insights: List<ReportInsight> = emptyList(),
    val isLoading: Boolean = true,
    val isGenerating: Boolean = false,
    val generatingTimeLeft: Int = 0,
    val generationCount: Int = 0,
    val hasFirebaseInsight: Boolean = false,
    val errorMessage: String = "",
    val medicationLogs: List<com.example.data.local.entity.MedicationLog> = emptyList(),
    val glucoseRecords: List<com.example.data.local.entity.GlucoseRecord> = emptyList(),
    val lifestyleRecords: List<com.example.data.local.entity.LifestyleRecord> = emptyList(),
    val groundedReportPhase: GroundedReportPhase = GroundedReportPhase.IDLE,
    val groundedReport: GroundedReportUiModel? = null,
    val groundedReportError: String? = null,
    val classicReportInsight: ReportInsight? = null
)

class ReportViewModel(private val application: YakSokApplication) : ViewModel() {
    fun getApplication() = application
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                ReportViewModel(application)
            }
        }
    }

    val reportManager = application.container.reportManager

    private val medicationRepo = application.container.medicationRepository
    private val glucoseRepo = application.container.glucoseRepository
    private val lifestyleRepo = application.container.lifestyleRepository
    private val reportRepo = application.container.reportRepository
    private val firestoreManager = application.container.firestoreManager
    private val groundedReportPipeline: GroundedReportPipeline = FakeGroundedReportPipeline()

    private val _uiState = MutableStateFlow(ReportUiState())
    val uiState: StateFlow<ReportUiState> = _uiState.asStateFlow()

    init {
        loadReport(7)
    }

    private var reportJob: kotlinx.coroutines.Job? = null
    private var reportGenerationJob: kotlinx.coroutines.Job? = null
    private var groundedReportJob: kotlinx.coroutines.Job? = null

    fun loadReport(days: Int, forceRefresh: Boolean = false) {
        if (!forceRefresh && _uiState.value.period == days && reportJob != null) {
            return
        }
        
        reportJob?.cancel()
        val endDateDate = java.util.Date()
        val endDateString = DateUtils.getCurrentDateString()
        val currentLocalDateString = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(endDateDate)
        val startDate = DateUtils.getStartDateForDaysAgo(days)

        reportJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(period = days, errorMessage = "", isLoading = true)
            
            val hasFirebaseInsight = firestoreManager.hasReportForTodayAndPeriod(currentLocalDateString, days)

            combine(
                medicationRepo.getLogsBetweenDates(startDate, endDateString),
                glucoseRepo.getRecordsBetweenDates(startDate, endDateString),
                lifestyleRepo.getRecordsBetweenDates(startDate, endDateString),
                reportRepo.getInsightsForDate(currentLocalDateString)
            ) { logs, glucose, lifestyle, allInsights ->
                val adherence = if (logs.isNotEmpty()) {
                    (logs.count { it.taken } * 100) / logs.size
                } else 0
                
                val avgSleep = if (lifestyle.isNotEmpty()) {
                    lifestyle.mapNotNull { it.sleepHours }.let { if(it.isEmpty()) 0f else it.average().toFloat() }
                } else 0f
                
                val avgStress = if (lifestyle.isNotEmpty()) {
                    lifestyle.mapNotNull { it.stressLevel?.toFloat() }.let { if(it.isEmpty()) 0f else it.average().toFloat() }
                } else 0f
                
                val existingInsightsForPeriod = allInsights.filter { it.periodDays == days }
                val count = if (existingInsightsForPeriod.isNotEmpty()) 1 else 0

                _uiState.value.copy(
                    period = days,
                    medicationAdherence = adherence,
                    glucoseRecordCount = glucose.size,
                    lifestyleRecordCount = lifestyle.size,
                    avgSleepHours = avgSleep,
                    avgStressLevel = avgStress,
                    insights = existingInsightsForPeriod,
                    isLoading = false,
                    generationCount = count,
                    hasFirebaseInsight = hasFirebaseInsight,
                    medicationLogs = logs,
                    glucoseRecords = glucose,
                    lifestyleRecords = lifestyle
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    suspend fun selfTest(): String {
        return reportManager.selfTest()
    }

    fun generateReport(days: Int) {
        val state = _uiState.value
        if (state.glucoseRecords.isEmpty()) {
            android.widget.Toast.makeText(application, "리포트를 만들려면 혈당 기록이 1건 이상 필요합니다.", android.widget.Toast.LENGTH_LONG).show()
            return
        }

        val input = GroundedReportInput(
            periodDays = days,
            glucoseRecords = state.glucoseRecords,
            medicationLogs = state.medicationLogs,
            lifestyleRecords = state.lifestyleRecords
        )
        reportGenerationJob?.cancel()
        reportGenerationJob = viewModelScope.launch {
            try {
                _uiState.value = _uiState.value.copy(
                    groundedReportPhase = GroundedReportPhase.IDLE,
                    groundedReport = null,
                    groundedReportError = null,
                    classicReportInsight = null
                )
                val generated = reportManager.generateReport(
                    context = application,
                    medicationLogs = input.medicationLogs,
                    glucoseRecords = input.glucoseRecords,
                    lifestyleRecords = input.lifestyleRecords,
                    reportRepo = reportRepo,
                    days = days
                )
                if (generated != null) {
                    val report = GroundedReportMapper.fromHealthReport(generated, input)
                    val classicInsight = ReportInsight(
                        date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                            .format(java.util.Date(report.generatedAt)),
                        periodDays = report.periodDays,
                        type = "당코치 통합 분석",
                        title = generated.title.orEmpty().ifBlank { report.headline },
                        summary = generated.summary.orEmpty().ifBlank { report.summary },
                        description = "",
                        advice = generated.payload.coordinatorAdvice,
                        actionPlan = kotlinx.serialization.json.Json.encodeToString(
                            com.example.data.ai.ReportPayload.serializer(),
                            generated.payload
                        ),
                        score = generated.score,
                        toneString = generated.payload.tone.name,
                        timestamp = report.generatedAt
                    )
                    _uiState.value = _uiState.value.copy(
                        groundedReportPhase = GroundedReportPhase.IDLE,
                        groundedReport = report,
                        groundedReportError = null,
                        classicReportInsight = classicInsight
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    groundedReportPhase = GroundedReportPhase.ERROR,
                    groundedReportError = "검증된 리포트를 저장하는 중 문제가 발생했습니다. 다시 시도해주세요."
                )
            } finally {
                reportGenerationJob = null
            }
        }
    }

    fun cancelReportGeneration() {
        reportGenerationJob?.cancel()
        reportGenerationJob = null
        reportManager.resetProgress()
        _uiState.value = _uiState.value.copy(
            groundedReportPhase = GroundedReportPhase.IDLE,
            groundedReport = null,
            groundedReportError = null,
            classicReportInsight = null
        )
    }

    fun cancelGenerationForNavigation() {
        reportGenerationJob?.cancel()
        reportGenerationJob = null
        groundedReportJob?.cancel()
        groundedReportJob = null
        reportManager.resetProgress()
        if (_uiState.value.groundedReportPhase != GroundedReportPhase.SUCCESS &&
            _uiState.value.groundedReportPhase != GroundedReportPhase.ERROR
        ) {
            _uiState.value = _uiState.value.copy(groundedReportPhase = GroundedReportPhase.IDLE)
        }
    }

    fun generateGroundedReport() {
        val state = _uiState.value
        val input = GroundedReportInput(
            periodDays = state.period,
            glucoseRecords = state.glucoseRecords,
            medicationLogs = state.medicationLogs,
            lifestyleRecords = state.lifestyleRecords
        )
        val hasRecords = input.glucoseRecords.isNotEmpty() ||
            input.medicationLogs.isNotEmpty() ||
            input.lifestyleRecords.isNotEmpty()
        if (!hasRecords) {
            _uiState.value = state.copy(
                groundedReportPhase = GroundedReportPhase.ERROR,
                groundedReportError = "리포트를 만들려면 혈당, 복약 또는 생활습관 기록이 1개 이상 필요합니다."
            )
            return
        }

        groundedReportJob?.cancel()
        groundedReportJob = viewModelScope.launch {
            try {
                val report = groundedReportPipeline.generate(input) { phase ->
                    _uiState.value = _uiState.value.copy(
                        groundedReportPhase = phase,
                        groundedReport = null,
                        groundedReportError = null
                    )
                }
                val reportJson = kotlinx.serialization.json.Json.encodeToString(
                    GroundedReportUiModel.serializer(),
                    report
                )
                reportRepo.insertInsight(
                    ReportInsight(
                        date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                            .format(java.util.Date()),
                        periodDays = report.periodDays,
                        type = "GROUNDED_REPORT_V1",
                        title = report.headline,
                        summary = report.summary,
                        description = "출처 추적과 수치 무결성 검증을 포함한 근거 기반 리포트",
                        advice = report.actions.joinToString("\n") { "${it.timeframe}: ${it.title}" },
                        actionPlan = reportJson,
                        timestamp = System.currentTimeMillis()
                    )
                )
                _uiState.value = _uiState.value.copy(
                    groundedReportPhase = GroundedReportPhase.SUCCESS,
                    groundedReport = report
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    groundedReportPhase = GroundedReportPhase.ERROR,
                    groundedReportError = "근거 기반 리포트를 만드는 중 문제가 발생했습니다. 다시 시도해주세요."
                )
            }
        }
    }

    fun dismissGroundedReport() {
        groundedReportJob?.cancel()
        _uiState.value = _uiState.value.copy(
            groundedReportPhase = GroundedReportPhase.IDLE,
            groundedReport = null,
            groundedReportError = null,
            classicReportInsight = null
        )
    }

    fun dismissClassicReport() {
        _uiState.value = _uiState.value.copy(classicReportInsight = null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    viewModel: ReportViewModel = viewModel(factory = ReportViewModel.Factory),
    onNavigateToArchive: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigate: (com.example.data.ai.TipTarget) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
        var visibleInsightType by remember { mutableStateOf(com.example.ui.screens.home.QuickInsightType.NONE) }
var showAiInfoDialog by remember { mutableStateOf(false) }
    var pendingReportDays by remember { mutableStateOf<Int?>(null) }
    var reopenCustomTips by rememberSaveable { mutableStateOf(false) }

        val generationProgressState by viewModel.reportManager.generationProgress.collectAsState()
    val generationStep by viewModel.reportManager.generationStep.collectAsState()
    val agentCalls by viewModel.reportManager.agentCalls.collectAsState()
    val generationError by viewModel.reportManager.lastError.collectAsState()
    val isGenerating = generationProgressState != com.example.data.ai.ReportProgress.IDLE && generationProgressState != com.example.data.ai.ReportProgress.ERROR
    val isGeminiReady = com.example.data.remote.BackendApiClient.isConfigured()
    val isReportResultVisible = uiState.classicReportInsight != null ||
        (uiState.groundedReportPhase == GroundedReportPhase.SUCCESS && uiState.groundedReport != null)
    
    val context = androidx.compose.ui.platform.LocalContext.current
        val application = context.applicationContext as com.example.YakSokApplication
    

    
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.loadReport(uiState.period, forceRefresh = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("건강 리포트", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    actions = {
                        if (!isReportResultVisible) {
                            IconButton(onClick = onNavigateToArchive) {
                                Icon(Icons.Default.Archive, contentDescription = "보관함", tint = Slate700)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                PeriodSegmentedButton(
                    selectedPeriod = uiState.period,
                    onPeriodSelect = { viewModel.loadReport(it, forceRefresh = false) }
                )
                
                Spacer(modifier = Modifier.height(10.dp))
                val avgFastingGlucose = uiState.glucoseRecords
                    .filter { it.measurementType == "공복" }
                    .takeIf { it.isNotEmpty() }
                    ?.map { it.glucoseValue }
                    ?.average()
                    ?.toInt()
                val avgPostMealGlucose = uiState.glucoseRecords
                    .filter { it.measurementType.contains("식후") }
                    .takeIf { it.isNotEmpty() }
                    ?.map { it.glucoseValue }
                    ?.average()
                    ?.toInt()
                val hasAnyRecords = uiState.glucoseRecords.isNotEmpty() || uiState.medicationLogs.isNotEmpty() || uiState.lifestyleRecords.isNotEmpty()
                val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()
                
                DangCoachSummaryCard(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    hasRecords = hasAnyRecords,
                    glucoseValue = avgFastingGlucose,
                    postMealGlucoseValue = avgPostMealGlucose,
                    medicationPercentage = uiState.medicationAdherence / 100f,
                    sleepHours = uiState.avgSleepHours,
                    lifestyleCount = uiState.lifestyleRecords.size,
                    moodValue = uiState.avgStressLevel,
                    onMedicationClick = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.MEDICATION },
                    onGlucoseClick = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.GLUCOSE },
                    onSleepClick = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.SLEEP },
                    onLifestyleClick = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.LIFESTYLE },
                    onMoodClick = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.MOOD },
                    canGenerate = !uiState.isLoading,
                    isModelReady = isGeminiReady,
                    
                    downloadProgress = null,
                    downloadedBytes = null,
                    totalBytes = null,
                    onDownloadClick = { 
                        android.widget.Toast.makeText(context, com.example.data.remote.BackendApiClient.configurationMessage(), android.widget.Toast.LENGTH_LONG).show()
                    },
                    onGenerateClick = {
                        if (uiState.glucoseRecords.isNotEmpty()) {
                            pendingReportDays = uiState.period
                        } else {
                            android.widget.Toast.makeText(context, "혈당 기록이 1건 이상 필요합니다.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
            
        } // End of inner Box
    } // End of Scaffold
 

    } // End of outer Box

    if (isGenerating) {
        GroundedReportGenerationLoading(
            generationStep = generationStep,
            agentCalls = agentCalls,
            onDismiss = viewModel::cancelReportGeneration
        )
    }
    

    DisposableEffect(Unit) {
        onDispose {
            viewModel.cancelGenerationForNavigation()
        }
    }

    ReportPracticalInsightDialog(
        type = visibleInsightType,
        uiState = uiState,
        onDismiss = { visibleInsightType = com.example.ui.screens.home.QuickInsightType.NONE }
    )
    

    if (generationProgressState == com.example.data.ai.ReportProgress.ERROR) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.reportManager.resetProgress() },
            title = { Text("분석 실패", fontWeight = FontWeight.Bold) },
            text = { Text(generationError.ifBlank { "리포트 생성 중 오류가 발생했습니다." }) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.reportManager.resetProgress() }) {
                    Text("확인", color = AppleBlue)
                }
            }
        )
    }

    if (showAiInfoDialog) {
        AiReportInfoDialog(onDismiss = { showAiInfoDialog = false })
    }

    pendingReportDays?.let { days ->
        com.example.ui.components.AiTransferConsentDialog(
            purpose = com.example.ui.components.AiTransferPurpose.REPORT,
            onConfirm = {
                pendingReportDays = null
                viewModel.generateReport(days)
            },
            onDismiss = { pendingReportDays = null }
        )
    }
    
    GroundedReportExperience(
        phase = uiState.groundedReportPhase,
        report = uiState.groundedReport,
        errorMessage = uiState.groundedReportError,
        onDismiss = viewModel::dismissGroundedReport,
        onRetry = {
            viewModel.dismissGroundedReport()
            pendingReportDays = uiState.period
        }
    )

    uiState.classicReportInsight?.let { insight ->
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
                viewModel.dismissClassicReport()
            }
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AiReportInfoDialog(onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("데이터 기반 맞춤 분석 안내", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    "앱에서 계산한 건강 점수와 기간별 요약을 바탕으로 Google Gemini가 건강관리 참고용 리포트를 작성합니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Slate700
                )
                AiAgentInfoItem(
                    label = "숫자 환각 검증",
                    desc = "서버가 AI 결과의 형식과 숫자를 전송한 요약값에 대조합니다. 검증을 통과하지 못한 결과는 표시하지 않습니다."
                )
                AiAgentInfoItem(
                    label = "AI 데이터 전송",
                    desc = "전송 전에 안내를 확인하고 동의하면 리포트 요약값 또는 선택한 처방전 이미지를 Cloudflare의 약속 AI 서버를 거쳐 Google Gemini로 전송합니다. 동의하지 않아도 수기 기록은 계속 사용할 수 있습니다."
                )
                
                AiAgentInfoItem(
                    label = "유의사항",
                    desc = "본 리포트는 건강 관리를 돕기 위한 참고 자료이며, 의학적 진단이나 치료를 대신할 수 없습니다. 건강에 이상이 있을 경우 반드시 전문의와 상담하시기 바랍니다."
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text("확인", color = AppleBlue, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = Color.White
    )
}

@Composable
fun AiAgentInfoItem(label: String, desc: String) {
    Column {
        Text(label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, color = Slate900)
        Spacer(modifier = Modifier.height(4.dp))
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = Slate600)
    }
}

@Composable
fun PremiumInsightCard(insight: ReportInsight) {
    var expanded by remember { mutableStateOf(false) }

    val primaryColor = AppleBlue
    val gradientColors = listOf(Color(0xFFEFF6FF), Color(0xFFDBEAFE), Color.White)

    val backgroundBrush = androidx.compose.ui.graphics.Brush.linearGradient(
        colors = gradientColors,
        start = androidx.compose.ui.geometry.Offset(0f, 0f),
        end = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )

    if (expanded) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { expanded = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = { expanded = false }
                    ),
                contentAlignment = Alignment.Center
            ) {
                var rotationX by remember { mutableFloatStateOf(0f) }
                var rotationY by remember { mutableFloatStateOf(0f) }
                var isPressed by remember { mutableStateOf(false) }

                val animatedRotationX by animateFloatAsState(targetValue = rotationX, label = "rotX", animationSpec = androidx.compose.animation.core.spring(stiffness = 200f))
                val animatedRotationY by animateFloatAsState(targetValue = rotationY, label = "rotY", animationSpec = androidx.compose.animation.core.spring(stiffness = 200f))
                val animatedScale by animateFloatAsState(targetValue = if (isPressed) 1.05f else 1f, label = "scale")

                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .graphicsLayer {
                            this.rotationX = animatedRotationX
                            this.rotationY = animatedRotationY
                            this.scaleX = animatedScale
                            this.scaleY = animatedScale
                            this.cameraDistance = 16f * density
                        }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull() ?: continue
                                    
                                    if (change.pressed) {
                                        isPressed = true
                                        val centerX = size.width / 2f
                                        val centerY = size.height / 2f
                                        val deltaX = change.position.x - centerX
                                        val deltaY = change.position.y - centerY
                                        
                                        rotationX = (-deltaY / centerY) * 15f
                                        rotationY = (deltaX / centerX) * 15f
                                    } else {
                                        isPressed = false
                                        rotationX = 0f
                                        rotationY = 0f
                                    }
                                }
                            }
                        }
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    shape = RoundedCornerShape(24.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                    border = androidx.compose.foundation.BorderStroke(2.dp, primaryColor.copy(alpha = 0.4f))
                ) {
                    Box(modifier = Modifier.background(backgroundBrush)) {
                        Column(modifier = Modifier.padding(24.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .background(if ((insight.score ?: 100) < 70) WarningColor.copy(alpha = 0.15f) else primaryColor.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "당코치의 AI조언",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if ((insight.score ?: 100) < 70) WarningColor else primaryColor,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = insight.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = Slate900,
                            )
                            if (insight.score != null) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("분석 점수", style = MaterialTheme.typography.labelMedium, color = Slate600)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(8.dp)
                                            .background(Color.White, RoundedCornerShape(4.dp))
                                            .border(1.dp, Slate200, RoundedCornerShape(4.dp))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth((insight.score ?: 0) / 100f)
                                                .background(primaryColor, RoundedCornerShape(4.dp))
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("${insight.score ?: 0}점", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = primaryColor)
                                }
                            }
                            if (insight.summary.isNotBlank()) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = insight.summary,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = primaryColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            if (insight.score == null && insight.description.contains("일부만 표시합니다")) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(androidx.compose.ui.graphics.Color(0xFFFFF8E1), RoundedCornerShape(8.dp))
                                        .border(1.dp, androidx.compose.ui.graphics.Color(0xFFFFECB3), RoundedCornerShape(8.dp))
                                        .padding(12.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFFFFB300), modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            insight.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = androidx.compose.ui.graphics.Color(0xFFFF8F00)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = insight.description,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                                    color = Slate800,
                                    fontWeight = FontWeight.Normal
                                )
                            }
                            if (insight.advice.isNotBlank()) {
                                Spacer(modifier = Modifier.height(24.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(16.dp))
                                        .border(1.dp, primaryColor.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                                        .padding(20.dp)
                                ) {
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Warning,
                                                contentDescription = "Advice",
                                                tint = androidx.compose.ui.graphics.Color(0xFFFFC107),
                                                modifier = Modifier.size(24.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "당코치의 조언",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = Slate900,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = insight.advice,
                                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                                            color = Slate700,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (insight.actionPlan.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(24.dp))
                                            Text(
                                                text = "맞춤 개선 팁",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = if ((insight.score ?: 100) < 70) WarningColor else AppleBlue,
                                                fontWeight = FontWeight.Black
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = insight.actionPlan,
                                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 24.sp),
                                                color = Slate800,
                                            )
                                            Spacer(modifier = Modifier.height(16.dp))
                                        }
                                        Button(
                                            onClick = { expanded = false },
                                            modifier = Modifier.fillMaxWidth().height(48.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = Slate900)
                                        ) {
                                            Text("확인했습니다", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Card(
                                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFFFF8E1)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().border(1.dp, androidx.compose.ui.graphics.Color(0xFFFFECB3), RoundedCornerShape(12.dp))
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Info, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFFFFB300))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "모든 리포트는 자가관리 참고용이며, 실제 의료적 판단은 반드시 의료진과 상담해 주세요.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = androidx.compose.ui.graphics.Color(0xFFFF8F00)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "생성일자: ${insight.date}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Slate400,
                                modifier = Modifier.align(Alignment.End)
                            )
                        }
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clickable { expanded = true },
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        border = border(2.dp, primaryColor.copy(alpha = 0.3f))
    ) {
        Box(modifier = Modifier.background(backgroundBrush)) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .background(if ((insight.score ?: 100) < 70) WarningColor.copy(alpha = 0.15f) else primaryColor.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "당코치의 AI조언",
                            style = MaterialTheme.typography.labelMedium,
                            color = if ((insight.score ?: 100) < 70) WarningColor else primaryColor,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Text(
                        text = insight.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Slate900,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (insight.score != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .background(Color.White, RoundedCornerShape(3.dp))
                                .border(1.dp, Slate200, RoundedCornerShape(3.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth((insight.score ?: 0) / 100f)
                                    .background(primaryColor, RoundedCornerShape(3.dp))
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("${insight.score ?: 0}점", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = primaryColor)
                    }
                }
                if (insight.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = insight.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Slate700,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFFFF8E1)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, androidx.compose.ui.graphics.Color(0xFFFFECB3), RoundedCornerShape(8.dp))
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFFFFB300), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "본 리포트는 의료적 판단을 대신할 수 없습니다.",
                            style = MaterialTheme.typography.labelSmall,
                            color = androidx.compose.ui.graphics.Color(0xFFFF8F00)
                        )
                    }
                }
            }
        }
    }
}

fun border(width: androidx.compose.ui.unit.Dp, color: Color) = androidx.compose.foundation.BorderStroke(width, color)

@Composable
fun PeriodSegmentedButton(selectedPeriod: Int, onPeriodSelect: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().height(48.dp)) {
        Button(
            onClick = { onPeriodSelect(7) },
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (selectedPeriod == 7) AppleBlue else Color.White,
                contentColor = if (selectedPeriod == 7) Color.White else Slate600
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = if (selectedPeriod == 7) 2.dp else 0.dp)
        ) {
            Text("최근 7일", fontWeight = if (selectedPeriod == 7) FontWeight.Bold else FontWeight.Normal)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Button(
            onClick = { onPeriodSelect(30) },
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (selectedPeriod == 30) AppleBlue else Color.White,
                contentColor = if (selectedPeriod == 30) Color.White else Slate600
            ),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = if (selectedPeriod == 30) 2.dp else 0.dp)
        ) {
            Text("최근 30일", fontWeight = if (selectedPeriod == 30) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
fun ReportStatCard(title: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(1.dp, Slate100, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = Slate500, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(8.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportPracticalInsightDialog(
    type: com.example.ui.screens.home.QuickInsightType,
    uiState: ReportUiState,
    onDismiss: () -> Unit
) {
    if (type == com.example.ui.screens.home.QuickInsightType.NONE) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 40.dp)
        ) {
            when (type) {
                com.example.ui.screens.home.QuickInsightType.MEDICATION -> {
                    InsightDialogHeader(title = "복약 패턴 분석", period = uiState.period, icon = Icons.Default.Medication, color = AppleBlue)
                    
                    val recentLogs = uiState.medicationLogs
                    val total = recentLogs.size
                    val taken = recentLogs.count { it.taken }
                    
                    InsightHeroMetric(
                        value = "${uiState.medicationAdherence}",
                        unit = "%",
                        subtitle = "총 복약 달성률 ($taken/$total)",
                        color = AppleBlue
                    )

                    if (recentLogs.isEmpty()) {
                        EmptyInsightRecord()
                    } else {
                        val groupedByDate = recentLogs.groupBy { it.scheduledDate.take(10) }
                        var perfectDays = 0
                        var missedDays = 0
                        
                        groupedByDate.forEach { (_, logsOfDay) ->
                            val successCount = logsOfDay.count { it.taken }
                            if (successCount == logsOfDay.size) {
                                perfectDays++
                            } else {
                                missedDays++
                            }
                        }
                        
                        InsightStatCards(
                            stat1Label = "완벽하게 복약한 날", stat1Value = "$perfectDays 일", stat1Color = AppleGreen,
                            stat2Label = "약 복용을 놓친 날", stat2Value = "$missedDays 일", stat2Color = AppleRed
                        )
                        
                        val analysisText = when {
                            uiState.medicationAdherence >= 90 -> "훌륭합니다! 거의 모든 약을 놓치지 않고 복용하셨네요. 앞으로도 이 패턴을 유지해주세요."
                            uiState.medicationAdherence >= 70 -> "잘 하고 계십니다. 다만 가끔 약을 잊는 날이 있으니, 알림 설정이나 잘 보이는 곳에 약을 두는 것을 추천합니다."
                            else -> "약 복용을 자주 잊고 계시네요. 루틴을 만들거나, 특정 행동과 약 복용을 연결해보는 것은 어떨까요?"
                        }
                        InsightAiFeedback(text = analysisText, color = AppleBlue)
                    }
                }
                
                com.example.ui.screens.home.QuickInsightType.GLUCOSE -> {
                    InsightDialogHeader(title = "혈당 패턴 분석", period = uiState.period, icon = Icons.Default.WaterDrop, color = AppleTeal)

                    val recentRecords = uiState.glucoseRecords
                    
                    if (recentRecords.isEmpty()) {
                        EmptyInsightRecord()
                    } else {
                        val avg = recentRecords.map { it.glucoseValue }.average().toInt()
                        val highCount = recentRecords.count { it.glucoseValue >= 130 }
                        val lowCount = recentRecords.count { it.glucoseValue < 70 }
                        val normalCount = recentRecords.size - highCount - lowCount
                        
                        InsightHeroMetric(
                            value = "$avg",
                            unit = "mg/dL",
                            subtitle = "평균 혈당",
                            color = AppleTeal
                        )
                        
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Slate50, RoundedCornerShape(20.dp))
                                .border(1.dp, Slate100, RoundedCornerShape(20.dp))
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            InsightStatRow(label = "양호", value = "$normalCount 건", color = AppleTeal)
                            HorizontalDivider(color = Slate200)
                            InsightStatRow(label = "주의", value = "$highCount 건", color = AppleRed)
                            HorizontalDivider(color = Slate200)
                            InsightStatRow(label = "저혈당", value = "$lowCount 건", color = AppleIndigo)
                        }
                        
                        Spacer(modifier = Modifier.height(20.dp))
                        
                        val analysisText = when {
                            lowCount > 0 -> "저혈당 기록이 감지되었습니다. 증상이 반복되면 의사와 상담을 권장합니다."
                            highCount >= 3 -> "혈당이 기준치를 초과하는 빈도가 높습니다. 식단 조절이 필요한 시점입니다."
                            else -> "비교적 안정적으로 혈당을 잘 관리하고 있습니다. 계속 이 흐름을 유지해주세요."
                        }
                        InsightAiFeedback(text = analysisText, color = AppleTeal)
                    }
                }
                
                com.example.ui.screens.home.QuickInsightType.SLEEP -> {
                    InsightDialogHeader(title = "수면 질 분석", period = uiState.period, icon = Icons.Default.Bedtime, color = AppleIndigo)

                    val recentRecords = uiState.lifestyleRecords
                    
                    if (recentRecords.isEmpty()) {
                        EmptyInsightRecord()
                    } else {
                        InsightHeroMetric(
                            value = String.format("%.1f", uiState.avgSleepHours),
                            unit = "시간",
                            subtitle = "평균 수면",
                            color = AppleIndigo
                        )
                        
                        val goodQualityCount = recentRecords.count { it.sleepHours != null && it.sleepHours >= 6.5f }
                        val poorQualityCount = recentRecords.count { it.sleepHours != null && it.sleepHours < 6.5f }
                        
                        InsightStatCards(
                            stat1Label = "충분한 수면", stat1Value = "$goodQualityCount 일", stat1Color = AppleIndigo,
                            stat2Label = "부족한 수면", stat2Value = "$poorQualityCount 일", stat2Color = AppleRed
                        )
                        
                        val analysisText = if (uiState.avgSleepHours < 6.0) "전반적으로 수면이 부족합니다. 수면 부족은 당 대사에 부정적인 영향을 미칠 수 있습니다."
                        else "권장 수면 시간을 대체로 잘 확보하고 있습니다."
                        InsightAiFeedback(text = analysisText, color = AppleIndigo)
                    }
                }
                
                com.example.ui.screens.home.QuickInsightType.MOOD -> {
                    InsightDialogHeader(title = "스트레스 지표", period = uiState.period, icon = Icons.Default.SentimentDissatisfied, color = androidx.compose.ui.graphics.Color(0xFFFFB300))

                    val recentRecords = uiState.lifestyleRecords
                    
                    if (recentRecords.isEmpty()) {
                        EmptyInsightRecord()
                    } else {
                        InsightHeroMetric(
                            value = String.format("%.1f", uiState.avgStressLevel),
                            unit = "/ 5.0",
                            subtitle = "평균 스트레스",
                            color = androidx.compose.ui.graphics.Color(0xFFFFB300)
                        )
                        
                        val highStressCount = recentRecords.count { it.stressLevel != null && it.stressLevel >= 4 }
                        
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Slate50, RoundedCornerShape(20.dp))
                                .border(1.dp, Slate100, RoundedCornerShape(20.dp))
                                .padding(20.dp)
                        ) {
                            InsightStatRow(label = "고강도 스트레스 감지 일수", value = "$highStressCount 일", color = androidx.compose.ui.graphics.Color(0xFFFFB300))
                        }
                        
                        Spacer(modifier = Modifier.height(20.dp))
                        
                        val analysisText = if (uiState.avgStressLevel >= 3.5) "스트레스 수치가 높습니다. 명상이나 가벼운 산책으로 기분을 환기해 보세요."
                        else "스트레스를 무난하게 관리하고 계시네요."
                        InsightAiFeedback(text = analysisText, color = androidx.compose.ui.graphics.Color(0xFFFFB300))
                    }
                }
                
                com.example.ui.screens.home.QuickInsightType.LIFESTYLE -> {
                    InsightDialogHeader(title = "생활습관 기록", period = uiState.period, icon = Icons.Outlined.CheckCircleOutline, color = AppleGreen)

                    val recentRecords = uiState.lifestyleRecords
                    
                    if (recentRecords.isEmpty()) {
                        EmptyInsightRecord()
                    } else {
                        val exerciseCount = recentRecords.count { it.exerciseMinutes != null && it.exerciseMinutes > 0 }
                        val mealCount = recentRecords.count { it.mealContent.isNotBlank() || it.mealPhotoUri.isNotBlank() }
                        
                        InsightHeroMetric(
                            value = "${recentRecords.size}",
                            unit = "회",
                            subtitle = "총 기록 횟수",
                            color = AppleGreen
                        )
                        
                        InsightStatCards(
                            stat1Label = "운동 기록 일수", stat1Value = "$exerciseCount 일", stat1Color = AppleGreen,
                            stat2Label = "식단 기록 횟수", stat2Value = "$mealCount 번", stat2Color = AppleTeal
                        )
                        
                        val analysisText = if (exerciseCount < uiState.period / 3) "운동량이 조금 부족해 보입니다. 가벼운 운동부터 시작해볼까요?"
                        else "생활 습관을 꾸준히 잘 기록하고 계시네요. 아주 좋은 습관입니다!"
                        InsightAiFeedback(text = analysisText, color = AppleGreen)
                    }
                }
                else -> {}
            }
        }
    }
}

@Composable
fun InsightDialogHeader(title: String, period: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(color.copy(alpha = 0.15f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Slate900)
            Text("최근 $period 일 기준", style = MaterialTheme.typography.bodyMedium, color = Slate500, fontWeight = FontWeight.Medium)
        }
    }
    Spacer(modifier = Modifier.height(24.dp))
}

@Composable
fun InsightHeroMetric(value: String, unit: String, subtitle: String, color: Color) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Black, color = color, letterSpacing = (-1).sp)
            Spacer(modifier = Modifier.width(6.dp))
            Text(unit, style = MaterialTheme.typography.titleLarge, color = Slate500, modifier = Modifier.padding(bottom = 10.dp), fontWeight = FontWeight.Bold)
        }
        Text(subtitle, style = MaterialTheme.typography.titleMedium, color = Slate600, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun InsightStatCards(stat1Label: String, stat1Value: String, stat1Color: Color, stat2Label: String, stat2Value: String, stat2Color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Slate50, RoundedCornerShape(20.dp))
                .border(1.dp, Slate100, RoundedCornerShape(20.dp))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stat1Label, style = MaterialTheme.typography.bodyMedium, color = Slate600, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(stat1Value, style = MaterialTheme.typography.titleLarge, color = stat1Color, fontWeight = FontWeight.Bold)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Slate50, RoundedCornerShape(20.dp))
                .border(1.dp, Slate100, RoundedCornerShape(20.dp))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stat2Label, style = MaterialTheme.typography.bodyMedium, color = Slate600, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(stat2Value, style = MaterialTheme.typography.titleLarge, color = stat2Color, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(modifier = Modifier.height(20.dp))
}

@Composable
fun InsightStatRow(label: String, value: String, color: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = Slate700, fontWeight = FontWeight.Medium)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
fun InsightAiFeedback(text: String, color: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.08f), RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyLarge,
            color = Slate800,
            fontWeight = FontWeight.Medium,
            lineHeight = 24.sp
        )
    }
}

@Composable
fun EmptyInsightRecord() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .background(Slate50, RoundedCornerShape(20.dp))
            .border(1.dp, Slate100, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text("기록이 없습니다.", color = Slate500, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun DangCoachSummaryCard(
    hasRecords: Boolean,
    glucoseValue: Int?,
    postMealGlucoseValue: Int?,
    medicationPercentage: Float,
    sleepHours: Float?,
    lifestyleCount: Int,
    moodValue: Float?,
    onMedicationClick: () -> Unit,
    onGlucoseClick: () -> Unit,
    onSleepClick: () -> Unit,
    onLifestyleClick: () -> Unit = {},
    onMoodClick: () -> Unit = {},
    canGenerate: Boolean = false,
    isModelReady: Boolean = true,
    
    downloadProgress: Float? = null,
    downloadedBytes: Long? = null,
    totalBytes: Long? = null,
    onDownloadClick: () -> Unit = {},
    onGenerateClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isGlucoseWarning = hasRecords && glucoseValue != null && (glucoseValue < 70 || glucoseValue > 140)
    val isMedicationWarning = hasRecords && medicationPercentage < 0.5f
    val isWarning = isGlucoseWarning || isMedicationWarning

    val mainImageRes = when {
        !hasRecords -> com.example.R.drawable.img_dang_coach_normal
        isGlucoseWarning -> com.example.R.drawable.img_dang_coach_warning // 혈당 경고
        isMedicationWarning -> com.example.R.drawable.img_dang_coach_advice // 복약 경고
        medicationPercentage == 1.0f && glucoseValue != null && glucoseValue in 70..140 -> com.example.R.drawable.img_dang_coach_best // 완벽
        else -> com.example.R.drawable.img_dang_coach_normal // 기본
    }

    val faceRes = when {
        !hasRecords -> com.example.R.drawable.img_dang_coach_face
        isGlucoseWarning -> com.example.R.drawable.img_dang_coach_alert
        isMedicationWarning -> com.example.R.drawable.img_dang_coach_face_worried
        medicationPercentage == 1.0f -> com.example.R.drawable.img_dang_coach_cheer
        else -> com.example.R.drawable.img_dang_coach_face
    }
    
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // DangCoach Header Card
        androidx.compose.material3.Card(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(18.dp),
                    spotColor = AppleBlue.copy(alpha = 0.1f)
                ),
            shape = RoundedCornerShape(18.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color.White),
            elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                // Left: Large Character
                Box(
                    modifier = Modifier
                        .width(90.dp)
                        .height(130.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "DangCoachFloat")
                    val floatOffset by infiniteTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 6f,
                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                            animation = androidx.compose.animation.core.tween(1500, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                        ),
                        label = "FloatY"
                    )
                    
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(id = mainImageRes),
                        contentDescription = "당코치",
                        modifier = Modifier
                            .fillMaxSize()
                            .offset(y = floatOffset.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }

                // Right: Info & Metrics
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 0.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Text & Circle row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    // Text Column
                    Column(modifier = Modifier.weight(1f).padding(top = 0.dp)) {
                        val titleText = when {
                            !hasRecords -> "시작이 반이에요!\n건강 기록을\n시작해보세요"
                            isGlucoseWarning -> "혈당 수치가\n높게 기록됐어요"
                            isMedicationWarning -> "조금 세심한\n관리가 필요해요"
                            medicationPercentage == 1.0f -> "완벽한 하루!\n당코치가 응원해요"
                            else -> "오늘도 건강한\n하루네요!"
                        }
                        val subText = when {
                            !hasRecords -> "당코치가 응원할게요!"
                            isGlucoseWarning -> "혈당 관리에\n주의가 필요해요."
                            isMedicationWarning -> "복약 관리에 주의가 필요해요."
                            medicationPercentage == 1.0f -> "이대로 좋은 습관을 유지해봐요."
                            else -> "현재의 좋은 상태를 유지하세요."
                        }
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = Slate900,
                            lineHeight = 24.sp,
                            fontSize = 18.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate600,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Adherence Ring (Top Right)
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clickable { onMedicationClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        val animatedPercentage by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = medicationPercentage,
                            animationSpec = androidx.compose.animation.core.tween(1000)
                        )
                        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                            drawArc(
                                color = Slate100,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 8.dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                            )
                            drawArc(
                                brush = androidx.compose.ui.graphics.Brush.linearGradient(
                                    if (isWarning) listOf(WarningColor, WarningColor) else listOf(AppleBlue, AppleBlue)
                                ),
                                startAngle = -90f,
                                sweepAngle = 360f * animatedPercentage,
                                useCenter = false,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 8.dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "복약 이행률",
                                color = Slate700,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "${(animatedPercentage * 100).toInt()}%",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = Slate900,
                                fontSize = 22.sp,
                                lineHeight = 25.sp
                            )
                        }
                    }
                    }
                }
            } // Closes 1110 Row
        } // Closes 1106 Column
    } // Closes DangCoach Header Card

    // Metrics Container
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top row: fasting and post-meal glucose averages
            Row(modifier = Modifier.fillMaxWidth().weight(1.2f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LargeMetricCard(
                    icon = Icons.Default.WaterDrop, 
                    label = "평균 공복혈당",
                    value = glucoseValue?.toString() ?: "-", 
                    unit = "mg/dL",
                    color = AppleTeal, 
                    onClick = onGlucoseClick, 
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
                LargeMetricCard(
                    icon = Icons.Default.WaterDrop,
                    label = "평균 식후혈당",
                    value = postMealGlucoseValue?.toString() ?: "-",
                    unit = "mg/dL",
                    color = AppleBlue, 
                    onClick = onGlucoseClick,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
            
            // Bottom row: Lifestyle stats
            Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallMetricCard(icon = Icons.Default.Bedtime, label = "수면 시간", value = String.format("%.1f", sleepHours ?: 0f), unit = "hr", onClick = onSleepClick, modifier = Modifier.weight(1f).fillMaxHeight())
                SmallMetricCard(icon = Icons.Outlined.CheckCircleOutline, label = "생활습관", value = "$lifestyleCount", unit = "회", onClick = onLifestyleClick, modifier = Modifier.weight(1f).fillMaxHeight())
                SmallMetricCard(icon = Icons.Default.SentimentDissatisfied, label = "스트레스", value = String.format("%.1f", moodValue ?: 0f), unit = "점", onClick = onMoodClick, modifier = Modifier.weight(1f).fillMaxHeight())
            }
        }

        // Generate Button inside Column
        if (canGenerate) {
            if (!isModelReady) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val isDownloading = downloadProgress != null && (downloadProgress ?: 0f) < 1f
                    
                    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition()
                    val alpha by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.5f,
                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                            animation = androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                        )
                    )
                    
                    androidx.compose.material3.Button(
                        onClick = onDownloadClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = if (isDownloading) Slate400 else Slate700),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        enabled = !isDownloading
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(24.dp).let { if (isDownloading) it.alpha(alpha) else it }, tint = Color.White)
                        Spacer(modifier = Modifier.width(8.dp))
                        
                        val buttonText = if (isDownloading) {
                            val percent = ((downloadProgress ?: 0f) * 100).toInt()
                            
                            val dBytes = downloadedBytes
                            val tBytes = totalBytes
                            val sizeText = if (dBytes != null && tBytes != null && tBytes > 0) {
                                val currentMb = dBytes!! / (1024 * 1024)
                                val totalMb = tBytes!! / (1024 * 1024)
                                " (${currentMb}MB / ${totalMb}MB)"
                            } else if (dBytes != null) {
                                val currentMb = dBytes!! / (1024 * 1024)
                                " (${currentMb}MB)"
                            } else {
                                " (계산 중...)"
                            }
                            "다운로드 중... $percent%$sizeText"
                        } else {
                            "Gemini API 키 설정 필요"
                        }
                        
                        Text(
                            buttonText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = if (isDownloading) Modifier.alpha(alpha) else Modifier
                        )
                    }
                    if (isDownloading) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { downloadProgress ?: 0f },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = AppleBlue,
                            trackColor = Slate200,
                            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    }
                }
            } else {
                androidx.compose.material3.Button(
                    onClick = onGenerateClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = AppleBlue),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                ) {
                    Text("건강 리포트 생성하기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    } // Closes Main Column
} // Closes DangCoachSummaryCard

@Composable
fun MetricItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, unit: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    // Deprecated in favor of LargeMetricCard and SmallMetricCard
}

@Composable
fun LargeMetricCard(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, unit: String, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    androidx.compose.material3.Card(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(14.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color.White),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp), tint = color)
                Spacer(modifier = Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, color = Slate700, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, color = Slate900, maxLines = 1, fontSize = 28.sp)
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    unit,
                    style = MaterialTheme.typography.titleMedium,
                    color = Slate500,
                    modifier = Modifier.padding(bottom = 4.dp),
                    fontSize = 14.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun SmallMetricCard(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, unit: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    androidx.compose.material3.Card(
        modifier = modifier
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(14.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(14.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color.White),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp), tint = Slate500)
                Spacer(modifier = Modifier.width(4.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = Slate600, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = Slate900, maxLines = 1)
                Spacer(modifier = Modifier.width(2.dp))
                Text(unit, style = MaterialTheme.typography.labelSmall, color = Slate500, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }

}
