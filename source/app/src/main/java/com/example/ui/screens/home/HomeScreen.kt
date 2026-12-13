package com.example.ui.screens.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import android.net.Uri
import android.widget.Toast
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.MedicationLog
import com.example.util.DateUtils
import com.example.util.visibleUserMemo
import com.example.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.*

data class HomeUiState(
    val todayDate: String = DateUtils.getCurrentDateString(),
    val todayLogs: List<MedicationLog> = emptyList(),
    val todayGlucoseValue: Int? = null,
    val todayGlucoseType: String? = null,
    val sleepHours: Float? = null,
    val moodValue: Float? = null,
    val recentPhotos: List<Pair<String, String>> = emptyList(), // Date, PhotoUri
    val isLoading: Boolean = true,
    
    val weeklyGlucose: List<com.example.data.local.entity.GlucoseRecord> = emptyList(),
    val weeklyLifestyle: List<com.example.data.local.entity.LifestyleRecord> = emptyList(),
    val weeklyMedicationLogs: List<MedicationLog> = emptyList()
)

enum class QuickInsightType {
    NONE, MEDICATION, GLUCOSE, SLEEP, MOOD, LIFESTYLE
}

class HomeViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                HomeViewModel(application)
            }
        }
    }

    private val medicationRepo = application.container.medicationRepository
    private val glucoseRepo = application.container.glucoseRepository
    private val lifestyleRepo = application.container.lifestyleRepository

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var historicalJob: Job? = null
    private var todayJob: Job? = null
    private var observedDate: String? = null
    private var ensureTodayLogsJob: Job? = null
    private val ensureTodayLogsMutex = Mutex()

    init {
        refreshData()
    }

    fun refreshData() {
        val today = DateUtils.getCurrentDateString()

        if (historicalJob?.isActive != true) {
            historicalJob = viewModelScope.launch {
                launch {
                    glucoseRepo.getAllRecords().collect { records ->
                        _uiState.update { it.copy(weeklyGlucose = records.sortedByDescending { r -> r.date }) }
                    }
                }
                launch {
                    lifestyleRepo.getAllRecords().collect { records ->
                        _uiState.update { it.copy(weeklyLifestyle = records.sortedByDescending { r -> r.date }) }
                    }
                }
                launch {
                    medicationRepo.getAllLogs().collect { records ->
                        _uiState.update { it.copy(weeklyMedicationLogs = records.sortedByDescending { r -> r.scheduledDate }) }
                    }
                }
            }
        }

        if (observedDate != today) {
            observedDate = today
            todayJob?.cancel()
            todayJob = viewModelScope.launch {
                combine(
                    medicationRepo.getLogsForDate(today),
                    medicationRepo.getAllMedications(),
                    glucoseRepo.getRecordsForDate(today),
                    lifestyleRepo.getAllRecords(),
                    lifestyleRepo.getRecordForDate(today)
                ) { logs, allMeds, glucoseRecords, allLifestyleRecords, todayLifestyle ->
                    val activeMedIds = allMeds.filter { it.active }.map { it.id }.toSet()
                    val validLogs = logs.filter { it.medicationId in activeMedIds }

                    val recentPhotos = allLifestyleRecords
                        .filter { it.mealPhotoUri.isNotBlank() }
                        .sortedByDescending { it.date }
                        .take(5)
                        .map { Pair(it.date, it.mealPhotoUri) }

                    HomeUiState(
                        todayDate = today,
                        todayLogs = validLogs,
                        todayGlucoseValue = glucoseRecords.maxByOrNull { it.id }?.glucoseValue,
                        todayGlucoseType = glucoseRecords.maxByOrNull { it.id }?.measurementType,
                        sleepHours = todayLifestyle?.sleepHours,
                        moodValue = todayLifestyle?.moodLevel?.toFloat(),
                        recentPhotos = recentPhotos,
                        isLoading = false
                    )
                }.collect { state ->
                    _uiState.update {
                        it.copy(
                            todayDate = state.todayDate,
                            todayLogs = state.todayLogs,
                            todayGlucoseValue = state.todayGlucoseValue,
                            todayGlucoseType = state.todayGlucoseType,
                            sleepHours = state.sleepHours,
                            moodValue = state.moodValue,
                            recentPhotos = state.recentPhotos,
                            isLoading = false
                        )
                    }
                }
            }
        }

        ensureTodayLogsJob?.cancel()
        ensureTodayLogsJob = viewModelScope.launch {
            ensureTodayLogsMutex.withLock {
                // Generate missing logs for the selected date.
                try {
                    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    val parsedDate = sdf.parse(today)
                    val calendar = java.util.Calendar.getInstance()
                    if (parsedDate != null) {
                        calendar.time = parsedDate
                    }
                    val todayDayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK).toString()

                    val meds = medicationRepo.getAllMedications().first()
                    val todayLogs = medicationRepo.getLogsForDate(today).first()
                    val existingIds = todayLogs.map { it.medicationId }.toSet()

                    val toInsert = meds.filter {
                        it.active &&
                            it.daysOfWeek.split(",").contains(todayDayOfWeek) &&
                            it.id !in existingIds
                    }

                    toInsert.forEach { med ->
                        medicationRepo.insertLog(com.example.data.local.entity.MedicationLog(
                            medicationId = med.id,
                            medicationName = med.name,
                            scheduledDate = today,
                            scheduledTime = String.format("%02d:%02d", med.hour, med.minute),
                            taken = false
                        ))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }


    fun toggleLogTaken(log: MedicationLog) {
        viewModelScope.launch {
            val isNowTaken = !log.taken
            val updatedLog = log.copy(
                taken = isNowTaken,
                takenAt = if (isNowTaken) System.currentTimeMillis() else null
            )
            medicationRepo.updateLog(updatedLog)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToMedicationAdd: () -> Unit,
    onNavigateToMedicationList: () -> Unit,
    onNavigateToGlucoseAdd: () -> Unit,
    onNavigateToGlucoseList: () -> Unit,
    onNavigateToLifestyleAdd: () -> Unit,
    onNavigateToLifestyleList: () -> Unit,
    onNavigateToReport: () -> Unit,
    onNavigateToProfile: () -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory)
) {
    val uiState by viewModel.uiState.collectAsState()

    val context = LocalContext.current
    var profileImageUri by remember { 
        val uid = (context.applicationContext as com.example.YakSokApplication).container.ownerUid
        mutableStateOf(com.example.data.auth.LocalProfilePhoto(context, uid).current())
    }

    var quickInsightDialog by remember { mutableStateOf(QuickInsightType.NONE) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val uid = (context.applicationContext as com.example.YakSokApplication).container.ownerUid
                profileImageUri = com.example.data.auth.LocalProfilePhoto(context, uid).current()
                
                viewModel.refreshData()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Format date for header
    val formattedDate = try {
        val inputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val outputFormat = SimpleDateFormat("yyyy년 M월 d일 E요일", Locale.KOREAN)
        val date = inputFormat.parse(uiState.todayDate)
        if (date != null) outputFormat.format(date) else uiState.todayDate
    } catch (e: Exception) {
        uiState.todayDate
    }

    val logs = uiState.todayLogs
    val isAllTaken = logs.isNotEmpty() && logs.all { it.taken }
    var hasShownToast by rememberSaveable { mutableStateOf(false) }
    
    LaunchedEffect(isAllTaken) {
        if (isAllTaken && !hasShownToast) {
            Toast.makeText(context, "수고 많으셨습니다! 오늘 약 복용을 100% 완료하셨습니다 🎉", Toast.LENGTH_LONG).show()
            hasShownToast = true
        } else if (!isAllTaken) {
            hasShownToast = false
        }
    }

    var showAllMedsSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.ic_launcher_mascot_head_2d),
                        contentDescription = null,
                        modifier = Modifier.size(44.dp).offset(x = (-4).dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("당연", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = Slate900, letterSpacing = (-0.5).sp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        formattedDate,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Slate400,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = onNavigateToProfile,
                        modifier = Modifier
                            .size(40.dp)
                            .shadow(elevation = 2.dp, shape = CircleShape)
                            .clip(CircleShape)
                            .background(Color(0xFFE2E8F0))
                    ) {
                        if (profileImageUri != null) {
                            val fallbackPainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Default.Person)
                            coil.compose.AsyncImage(
                                model = coil.request.ImageRequest.Builder(LocalContext.current).data(profileImageUri).crossfade(true).build(),
                                contentDescription = "프로필",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                                placeholder = fallbackPainter,
                                error = fallbackPainter
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "프로필",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }
        },
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // -- TODAY'S MEDICATION SUMMARY --
            val takenCount = logs.count { it.taken }
            val remainingCount = logs.size - takenCount
                val percentage = if (logs.isNotEmpty()) (takenCount.toFloat() / logs.size) else 0f
                val animatedPercentage by androidx.compose.animation.core.animateFloatAsState(targetValue = percentage, animationSpec = androidx.compose.animation.core.tween(1000))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(elevation = 6.dp, shape = RoundedCornerShape(18.dp), spotColor = AppleBlue.copy(alpha = 0.1f))
                        .background(Color.White, RoundedCornerShape(18.dp))
                        .clickable { quickInsightDialog = QuickInsightType.MEDICATION }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.background(AppleBlue.copy(alpha=0.1f), CircleShape).padding(7.dp)) {
                                Icon(Icons.Default.Medication, contentDescription=null, tint=AppleBlue, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(7.dp))
                            Text("오늘의 복약", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Slate900)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (logs.isEmpty()) "일정 없음" else if (remainingCount > 0) "남은 약 ${remainingCount}개" else "완료 🎉",
                            style = MaterialTheme.typography.bodyMedium, color = Slate500
                        )
                    }
                    
                    Box(modifier = Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawArc(color = Slate100, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))
                            drawArc(brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(AppleTeal, AppleBlue)), startAngle = -90f, sweepAngle = 360f * animatedPercentage, useCenter = false, style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round))
                        }
                        Text("${(animatedPercentage * 100).toInt()}%", fontSize = 16.sp, fontWeight = FontWeight.Black, color = Slate900)
                    }
                }
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("복약 리스트", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Slate800)
                Text("전체 관리", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Slate400, modifier = Modifier.clickable { onNavigateToMedicationList() }.padding(4.dp))
            }

            if (logs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .shadow(
                            elevation = 6.dp,
                            shape = RoundedCornerShape(14.dp),
                            spotColor = AppleBlue.copy(alpha = 0.1f)
                        )
                        .background(Color.White, RoundedCornerShape(14.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = Slate400, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("오늘 예정된 복약 일정이 없습니다.", style = MaterialTheme.typography.titleMedium, color = Slate500, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    if (logs.size <= 4) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            logs.forEach { log ->
                                MedicationLogCard(
                                    log = log,
                                    onToggle = { viewModel.toggleLogTaken(log) },
                                    modifier = if (logs.size == 4) Modifier.weight(1f) else Modifier
                                )
                            }
                        }
                    } else {
                        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            items(logs) { log ->
                                MedicationLogCard(log = log, onToggle = { viewModel.toggleLogTaken(log) })
                            }
                        }

                        if (listState.canScrollBackward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .background(
                                        androidx.compose.ui.graphics.Brush.verticalGradient(
                                            colors = listOf(BackgroundColor, BackgroundColor, Color.Transparent)
                                        )
                                    )
                            )
                        }

                        if (listState.canScrollForward) {
                            val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition()
                            val alpha by infiniteTransition.animateFloat(
                                initialValue = 0.2f,
                                targetValue = 1f,
                                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                    animation = androidx.compose.animation.core.tween(800, easing = androidx.compose.animation.core.LinearEasing),
                                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                                )
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, BackgroundColor, BackgroundColor)
                                    ))
                                    .padding(top = 10.dp, bottom = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "아래로 스크롤하여 더보기",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Slate400.copy(alpha = alpha),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // -- HEALTH METRICS GRID --
                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Glucose
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().shadow(elevation = 6.dp, shape = RoundedCornerShape(14.dp), spotColor = AppleBlue.copy(alpha = 0.1f)).background(Color.White, RoundedCornerShape(14.dp)).clickable { quickInsightDialog = QuickInsightType.GLUCOSE }.padding(12.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
                                Icon(Icons.Default.WaterDrop, contentDescription=null, tint=AppleTeal, modifier=Modifier.size(18.dp))
                                Spacer(modifier=Modifier.width(4.dp))
                                Text("혈당", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Slate700)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(uiState.todayGlucoseValue?.toString() ?: "-", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Slate900)
                        }
                    }
                    // Sleep
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().shadow(elevation = 6.dp, shape = RoundedCornerShape(14.dp), spotColor = AppleBlue.copy(alpha = 0.1f)).background(Color.White, RoundedCornerShape(14.dp)).clickable { quickInsightDialog = QuickInsightType.SLEEP }.padding(12.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
                                Icon(Icons.Default.Bedtime, contentDescription=null, tint=AppleIndigo, modifier=Modifier.size(18.dp))
                                Spacer(modifier=Modifier.width(4.dp))
                                Text("수면", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Slate700)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(uiState.sleepHours?.toString() ?: "-", fontSize = 24.sp, fontWeight = FontWeight.Black, color = Slate900)
                        }
                    }
                    // Mood
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().shadow(elevation = 6.dp, shape = RoundedCornerShape(14.dp), spotColor = AppleBlue.copy(alpha = 0.1f)).background(Color.White, RoundedCornerShape(14.dp)).clickable { quickInsightDialog = QuickInsightType.MOOD }.padding(12.dp)) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
                                Text("기분", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Slate700)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            val emotionIcon = when (uiState.moodValue) {
                                5f -> Icons.Default.SentimentVerySatisfied; 4f -> Icons.Default.SentimentSatisfiedAlt
                                3f -> Icons.Default.SentimentNeutral; 2f -> Icons.Default.SentimentDissatisfied
                                1f -> Icons.Default.SentimentVeryDissatisfied; else -> Icons.Default.SentimentNeutral
                            }
                            Icon(emotionIcon, contentDescription=null, tint=if(uiState.moodValue != null) AppleTeal else Slate400, modifier = Modifier.size(26.dp))
                        }
                    }
                }

            // -- QUICK ACTION BUTTONS --
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onNavigateToMedicationAdd, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = AppleBlue)) {
                    Icon(Icons.Default.Add, contentDescription=null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("약 등록", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                Button(onClick = onNavigateToGlucoseAdd, modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = AppleTeal)) {
                    Icon(Icons.Default.WaterDrop, contentDescription=null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("혈당 기록", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }

    if (showAllMedsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAllMedsSheet = false },
            containerColor = BackgroundColor,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                Text("전체 복약 리스트", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                Spacer(modifier = Modifier.height(16.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                    items(logs) { log ->
                        MedicationLogCard(log = log, onToggle = { viewModel.toggleLogTaken(log) })
                    }
                }
            }
        }
    }

    PracticalInsightDialog(
        type = quickInsightDialog,
        uiState = uiState,
        onDismiss = { quickInsightDialog = QuickInsightType.NONE }
    )
}

@Composable
fun MedicationLogCard(
    log: MedicationLog,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isTaken = log.taken
    val cardBg = if (isTaken) Slate50 else Color.White
    val titleColor = if (isTaken) Slate400 else Slate800
    val timeColor = if (isTaken) Slate400 else AppleBlue
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(14.dp), spotColor = AppleBlue.copy(alpha = 0.1f))
            .background(cardBg, RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 12.dp, horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    log.medicationName,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AccessTime, contentDescription = "시간", modifier = Modifier.size(18.dp), tint = timeColor)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(log.scheduledTime, fontSize = 15.sp, color = timeColor, fontWeight = FontWeight.Bold)
                    
                    log.memo.visibleUserMemo()?.let { memo ->
                        Spacer(modifier = Modifier.width(10.dp))
                        Icon(Icons.Default.Info, contentDescription = "메모", modifier = Modifier.size(17.dp), tint = Slate400)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(memo, fontSize = 13.sp, color = Slate400, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
            
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(if (isTaken) AppleBlue else Color.Transparent, CircleShape)
                    .border(2.dp, if (isTaken) Color.Transparent else Slate400, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isTaken) {
                    Icon(Icons.Default.Check, contentDescription = "완료", tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}


