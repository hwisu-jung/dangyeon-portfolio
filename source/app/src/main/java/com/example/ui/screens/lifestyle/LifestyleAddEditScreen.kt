package com.example.ui.screens.lifestyle

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.YakSokTextField
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.health.SamsungHealthAvailability
import com.example.data.food.FoodNutritionItem
import com.example.data.local.entity.HealthDailySummary
import com.example.data.local.entity.LifestyleRecord
import com.example.util.DateUtils
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import java.time.LocalDate
import java.text.NumberFormat
import java.util.Locale

import androidx.compose.ui.Alignment

private val SAVED_FOOD_PATTERN = Regex(
    "(?:^| · )(.+?) ([0-9]+(?:\\.[0-9]+)?) kcal \\((.+?) 기준\\)(?= · |$)"
)

private fun parseSavedFoods(value: String): List<FoodNutritionItem> = SAVED_FOOD_PATTERN
    .findAll(value)
    .map { match ->
        FoodNutritionItem(
            name = match.groupValues[1],
            calories = match.groupValues[2],
            basis = match.groupValues[3]
        )
    }
    .toList()

class LifestyleAddEditViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                LifestyleAddEditViewModel(application)
            }
        }
    }

    private val repository = application.container.lifestyleRepository
    private val samsungHealthRepository = application.container.samsungHealthRepository
    
    var date by mutableStateOf(DateUtils.getCurrentDateString())
    var exerciseMinutes by mutableStateOf("")
    var sleepHours by mutableStateOf("")
    var waterCups by mutableStateOf("")
    var stressLevel by mutableStateOf<Float?>(null)
    var moodLevel by mutableStateOf<Float?>(null)
    var fatigueLevel by mutableStateOf<Float?>(null)
    var bodyConditionMemo by mutableStateOf("")
    var mealContent by mutableStateOf("")
    var mealPhotoUri by mutableStateOf("")
    var nutritionInfo by mutableStateOf("")
    var selectedFoods by mutableStateOf<List<FoodNutritionItem>>(emptyList())
    var freeMemo by mutableStateOf("")

    var healthSummary by mutableStateOf<HealthDailySummary?>(null)
        private set
    var isHealthImporting by mutableStateOf(false)
        private set
    var healthMessage by mutableStateOf<String?>(null)
        private set
    var showHealthReplacementDialog by mutableStateOf(false)
        private set

    private var recordId: Long? = null
    private var healthSummaryJob: Job? = null
    private var pendingHealthSummary: HealthDailySummary? = null

    fun loadRecord(id: Long) {
        if (id != -1L) {
            recordId = id
            viewModelScope.launch {
                repository.getRecentRecords(100).collect { records ->
                    records.find { it.id == id }?.let {
                        date = it.date
                        exerciseMinutes = it.exerciseMinutes?.toString() ?: ""
                        sleepHours = it.sleepHours?.toString() ?: ""
                        waterCups = it.waterCups?.toString() ?: ""
                        stressLevel = if ((it.stressLevel ?: 0) in 1..5) it.stressLevel!!.toFloat() else 3f
                        moodLevel = if ((it.moodLevel ?: 0) in 1..5) it.moodLevel!!.toFloat() else 3f
                        fatigueLevel = if ((it.fatigueLevel ?: 0) in 1..5) it.fatigueLevel!!.toFloat() else 3f
                        bodyConditionMemo = it.bodyConditionMemo
                        mealContent = it.mealContent
                        mealPhotoUri = it.mealPhotoUri
                        nutritionInfo = it.nutritionInfo
                        selectedFoods = parseSavedFoods(it.nutritionInfo)
                        freeMemo = it.freeMemo
                    }
                }
            }
        } else {
            viewModelScope.launch {
                repository.getRecentRecords(30).collect { records ->
                    records.find { it.date == date }?.let {
                        recordId = it.id
                        val savedFoods = if (it.createdAt < 0L) {
                            emptyList()
                        } else {
                            parseSavedFoods(it.nutritionInfo)
                        }
                        exerciseMinutes = it.exerciseMinutes?.toString() ?: ""
                        sleepHours = it.sleepHours?.toString() ?: ""
                        waterCups = it.waterCups?.toString() ?: ""
                        stressLevel = if ((it.stressLevel ?: 0) in 1..5) it.stressLevel!!.toFloat() else 3f
                        moodLevel = if ((it.moodLevel ?: 0) in 1..5) it.moodLevel!!.toFloat() else 3f
                        fatigueLevel = if ((it.fatigueLevel ?: 0) in 1..5) it.fatigueLevel!!.toFloat() else 3f
                        bodyConditionMemo = it.bodyConditionMemo
                        mealContent = if (it.createdAt < 0L) "" else it.mealContent
                        mealPhotoUri = ""
                        nutritionInfo = if (savedFoods.isEmpty()) "" else it.nutritionInfo
                        selectedFoods = savedFoods
                        freeMemo = it.freeMemo
                    }
                }
            }
        }
    }

    fun saveRecord(onComplete: () -> Unit) {
        val exercise = exerciseMinutes.toIntOrNull() ?: 0
        val sleep = sleepHours.toFloatOrNull() ?: 0f
        val water = waterCups.toIntOrNull() ?: 0
        val stress = stressLevel?.toInt() ?: 3
        val mood = moodLevel?.toInt() ?: 3
        val fatigue = fatigueLevel?.toInt() ?: 3
        
        viewModelScope.launch {
            val record = LifestyleRecord(
                id = recordId ?: 0L,
                date = date,
                exerciseMinutes = exercise,
                sleepHours = sleep,
                waterCups = water,
                stressLevel = stress,
                moodLevel = mood,
                fatigueLevel = fatigue,
                bodyConditionMemo = bodyConditionMemo,
                mealContent = mealContent,
                mealPhotoUri = mealPhotoUri,
                nutritionInfo = nutritionInfo,
                freeMemo = freeMemo
            )
            if (recordId == null || recordId == -1L) {
                repository.insertRecord(record)
            } else {
                repository.updateRecord(record)
            }
            onComplete()
        }
    }

    fun observeHealthSummary() {
        healthSummaryJob?.cancel()
        healthSummaryJob = viewModelScope.launch {
            samsungHealthRepository.observeSummary(date).collect { summary ->
                healthSummary = summary?.takeIf { it.hasAnyData }
            }
        }
    }

    fun startSamsungHealthImport(activity: Activity) {
        if (isHealthImporting) return
        when (samsungHealthRepository.availability()) {
            SamsungHealthAvailability.UNAVAILABLE -> {
                healthMessage = "삼성 헬스가 설치되어 있고 사용 가능한 상태인지 확인해 주세요."
            }
            SamsungHealthAvailability.AVAILABLE -> viewModelScope.launch {
                isHealthImporting = true
                try {
                    val granted = samsungHealthRepository.requestPermissions(activity)
                    if (!granted) {
                        healthMessage = "권한이 허용되지 않아 삼성 헬스 기록을 가져오지 못했습니다."
                        return@launch
                    }
                    importSamsungHealth()
                } catch (error: Exception) {
                    healthMessage = error.message?.takeIf { it.isNotBlank() }
                        ?: "삼성 헬스 기록을 가져오는 중 문제가 발생했습니다."
                } finally {
                    isHealthImporting = false
                }
            }
        }
    }

    fun confirmHealthValueReplacement() {
        pendingHealthSummary?.let { applyHealthValues(it, overwriteExisting = true) }
        pendingHealthSummary = null
        showHealthReplacementDialog = false
        healthMessage = "삼성 헬스 기록을 입력란에 적용했습니다."
    }

    fun keepManualHealthValues() {
        pendingHealthSummary = null
        showHealthReplacementDialog = false
        healthMessage = "기존 수기 입력값을 유지했습니다. 삼성 헬스 요약은 저장됐어요."
    }

    fun clearHealthMessage() {
        healthMessage = null
    }

    private suspend fun importSamsungHealth() {
        val selectedDate = LocalDate.parse(date)
        val imported = samsungHealthRepository.importSamsungHealth(selectedDate)
        if (!imported.hasAnyData) {
            healthMessage = "선택한 날짜에 삼성 헬스 기록이 없습니다."
            return
        }
        healthSummary = imported

        val hasConflict = hasConflictingHealthValues(imported)
        applyHealthValues(imported, overwriteExisting = false)
        if (hasConflict) {
            pendingHealthSummary = imported
            showHealthReplacementDialog = true
        } else {
            healthMessage = "삼성 헬스 기록을 불러왔습니다."
        }
    }

    private fun hasConflictingHealthValues(summary: HealthDailySummary): Boolean {
        val existingExercise = exerciseMinutes.toIntOrNull()?.takeIf { it > 0 }
        val existingSleepMinutes = sleepHours.toFloatOrNull()
            ?.takeIf { it > 0f }
            ?.times(60)
            ?.toInt()
        return (summary.exerciseMinutes != null && existingExercise != null &&
            summary.exerciseMinutes != existingExercise) ||
            (summary.sleepMinutes != null && existingSleepMinutes != null &&
                summary.sleepMinutes != existingSleepMinutes)
    }

    private fun applyHealthValues(summary: HealthDailySummary, overwriteExisting: Boolean) {
        summary.exerciseMinutes?.let { importedMinutes ->
            if (overwriteExisting || exerciseMinutes.toIntOrNull().let { it == null || it <= 0 }) {
                exerciseMinutes = importedMinutes.toString()
            }
        }
        summary.sleepMinutes?.let { importedMinutes ->
            if (overwriteExisting || sleepHours.toFloatOrNull().let { it == null || it <= 0f }) {
                sleepHours = formatSleepHours(importedMinutes)
            }
        }
    }

    private fun formatSleepHours(minutes: Int): String {
        val hours = minutes / 60f
        return if (minutes % 60 == 0) {
            hours.toInt().toString()
        } else {
            "%.1f".format(Locale.US, hours)
        }
    }
    
    fun deleteRecord(onComplete: () -> Unit) {
        if (recordId != null && recordId != -1L) {
            viewModelScope.launch {
                repository.deleteRecord(recordId!!)
                onComplete()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomThickSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    color: Color = AppleBlue
) {
    val safeValue = value.coerceIn(1f, 5f)
    val thumbHorizontalOffset = if (safeValue == 1f) 16.dp else (-16).dp
    var showTooltip by remember { mutableStateOf(false) }
    var tooltipJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Slider(
            value = safeValue,
            onValueChange = { newValue ->
                val rounded = Math.round(newValue).toFloat()
                onValueChange(rounded)
                showTooltip = true
                tooltipJob?.cancel()
                tooltipJob = coroutineScope.launch {
                    kotlinx.coroutines.delay(1500L)
                    showTooltip = false
                }
            },
            valueRange = 1f..5f,
            steps = 3,
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            thumb = {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .offset(x = thumbHorizontalOffset),
                    contentAlignment = Alignment.Center
                ) {
                    if (showTooltip) {
                        Surface(
                            color = color,
                            shape = RoundedCornerShape(8.dp),
                            shadowElevation = 4.dp,
                            modifier = Modifier.offset(y = (-30).dp)
                        ) {
                            Text(
                                text = "${safeValue.toInt()}",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(Color.White, RoundedCornerShape(11.dp))
                            .border(1.5.dp, Slate200, RoundedCornerShape(11.dp))
                    )
                }
            },
            track = { sliderState ->
                val fraction = (sliderState.value - 1f) / 4f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                ) {
                    if (fraction == 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Slate200, RoundedCornerShape(16.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                .height(32.dp)
                                .background(color, RoundedCornerShape(16.dp))
                        )
                    }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifestyleAddEditScreen(
    recordId: Long = -1L,
    focusTab: String? = null,
    onNavigateBack: () -> Unit,
    viewModel: LifestyleAddEditViewModel = viewModel(factory = LifestyleAddEditViewModel.Factory)
) {
    LaunchedEffect(recordId) {
        viewModel.loadRecord(recordId)
    }

    LaunchedEffect(viewModel.date) {
        viewModel.observeHealthSummary()
    }
    
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showFoodSearch by rememberSaveable { mutableStateOf(false) }
    val formScrollState = rememberScrollState()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel.healthMessage) {
        viewModel.healthMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearHealthMessage()
        }
    }

    if (showFoodSearch) {
        FoodSearchScreen(
            initialSelectedFoods = viewModel.selectedFoods,
            onNavigateBack = { showFoodSearch = false },
            onSave = { foods ->
                viewModel.selectedFoods = foods
                viewModel.mealContent = foods.joinToString(", ") { it.name }
                viewModel.nutritionInfo = foods.joinToString(" · ") {
                    "${it.name} ${it.calories} kcal (${it.basis} 기준)"
                }
                showFoodSearch = false
            }
        )
        return
    }

    val screenTitle = when (focusTab) {
        "MORNING" -> "아침 기록"
        "AFTERNOON" -> "생활 습관 기록"
        "EVENING" -> "하루 마무리 기록"
        else -> "생활습관 기록"
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text(screenTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기", tint = Slate900)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Surface(
                modifier = Modifier.navigationBarsPadding(),
                color = BackgroundColor
            ) {
                Button(
                    onClick = { viewModel.saveRecord(onNavigateBack) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("저장하기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(formScrollState, enabled = focusTab == null)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            
            Box(modifier = Modifier.fillMaxWidth().clickable {
                val cal = java.util.Calendar.getInstance()
                val parts = viewModel.date.split("-")
                if (parts.size == 3) {
                    cal.set(parts[0].toIntOrNull() ?: cal.get(java.util.Calendar.YEAR), (parts[1].toIntOrNull() ?: (cal.get(java.util.Calendar.MONTH) + 1)) - 1, parts[2].toIntOrNull() ?: cal.get(java.util.Calendar.DAY_OF_MONTH))
                }
                android.app.DatePickerDialog(
                    context,
                    { _, year, month, dayOfMonth ->
                        viewModel.date = String.format("%04d-%02d-%02d", year, month + 1, dayOfMonth)
                    },
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    cal.get(java.util.Calendar.DAY_OF_MONTH)
                ).show()
            }) {
                YakSokTextField(
                    value = viewModel.date,
                    onValueChange = {},
                    label = "기록일",
                    readOnly = true,
                    enabled = true,
                    disabledContainerColor = Slate50,
                    disabledTextColor = Slate900,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    context.findActivity()?.let(viewModel::startSamsungHealthImport)
                },
                enabled = com.example.BuildConfig.DEBUG && !viewModel.isHealthImporting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppleBlue,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (viewModel.isHealthImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (viewModel.isHealthImporting) {
                        "삼성 헬스 데이터 불러오는 중"
                    } else {
                        if (com.example.BuildConfig.DEBUG) "삼성 헬스 데이터 가져오기" else "삼성 헬스 가져오기는 이 빌드에서 사용할 수 없어요"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            viewModel.healthSummary?.let { summary ->
                SamsungHealthSummaryCard(summary = summary)
            }

            val showMorning = focusTab == null || focusTab == "MORNING"
            val showAfternoon = focusTab == null || focusTab == "AFTERNOON"
            val showEvening = focusTab == null || focusTab == "EVENING"

            if (showMorning) {
                // Sleep Hours
                YakSokTextField(
                    value = viewModel.sleepHours,
                    onValueChange = { viewModel.sleepHours = it },
                    label = "총 수면 시간을 입력하세요",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "피로도를 입력하세요 (1-5)",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = Slate700,
                        modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                    )
                    CustomThickSlider(
                        value = viewModel.fatigueLevel ?: 3f,
                        onValueChange = { viewModel.fatigueLevel = it },
                        color = AppleBlue
                    )
                }

                YakSokTextField(
                    value = viewModel.bodyConditionMemo,
                    onValueChange = { viewModel.bodyConditionMemo = it },
                    label = "오늘 아침의 몸 상태를 메모해주세요",
                    modifier = Modifier.fillMaxWidth().height(100.dp),
                    maxLines = 3,
                    singleLine = false
                )
            }

            if (showAfternoon) {
                // Exercise Minutes
                YakSokTextField(
                    value = viewModel.exerciseMinutes,
                    onValueChange = { viewModel.exerciseMinutes = it },
                    label = "오늘 운동한 시간을 분 단위로 입력하세요",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                // Water Cups
                YakSokTextField(
                    value = viewModel.waterCups,
                    onValueChange = { viewModel.waterCups = it },
                    label = "오늘 물을 몇 컵 마셨는지 입력하세요",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        YakSokTextField(
                            value = viewModel.mealContent,
                            onValueChange = {},
                            label = "식사 메뉴를 입력하세요",
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { showFoodSearch = true }
                        )
                    }

                    val totalCalories = viewModel.selectedFoods
                        .sumOf { it.calories.toDoubleOrNull() ?: 0.0 }
                    val totalCaloriesText = if (totalCalories % 1.0 == 0.0) {
                        totalCalories.toInt().toString()
                    } else {
                        "%.1f".format(totalCalories)
                    }
                    Text(
                        text = "총합 ${totalCaloriesText}kcal",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = AppleBlue,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 8.dp, end = 4.dp)
                    )
                }

            }

            if (showEvening) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "오늘 하루의 스트레스 (1-5)",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = Slate700,
                        modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                    )
                    CustomThickSlider(
                        value = viewModel.stressLevel ?: 3f,
                        onValueChange = { viewModel.stressLevel = it },
                        color = AppleBlue
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "오늘 하루의 기분 (1-5)",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = Slate700,
                        modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                    )
                    CustomThickSlider(
                        value = viewModel.moodLevel ?: 3f,
                        onValueChange = { viewModel.moodLevel = it },
                        color = AppleBlue
                    )
                }

                YakSokTextField(
                    value = viewModel.freeMemo,
                    onValueChange = { viewModel.freeMemo = it },
                    label = "오늘 하루 마무리 메모",
                    modifier = Modifier.fillMaxWidth().height(100.dp),
                    maxLines = 3,
                    singleLine = false
                )
            }

            if (recordId != -1L) {
                OutlinedButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE53935)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("삭제하기")
                }
            }
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                title = { Text("기록 삭제") },
                text = { Text("이 기록을 정말 삭제하시겠습니까?") },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteDialog = false
                        viewModel.deleteRecord(onNavigateBack)
                    }) {
                        Text("삭제", color = Color(0xFFE53935))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text("취소")
                    }
                }
            )
        }

        if (viewModel.showHealthReplacementDialog) {
            AlertDialog(
                onDismissRequest = viewModel::keepManualHealthValues,
                title = { Text("기존 입력값을 바꿀까요?") },
                text = {
                    Text("운동 또는 수면 시간이 이미 입력되어 있습니다. 삼성 헬스에서 가져온 값으로 교체할 수 있어요.")
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmHealthValueReplacement) {
                        Text("삼성 헬스 값 적용")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::keepManualHealthValues) {
                        Text("수기 입력 유지")
                    }
                }
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SamsungHealthSummaryCard(
    summary: HealthDailySummary,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable(summary.date, summary.importedAt) { mutableStateOf(false) }
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.KOREA) }
    val compactMetrics = buildList {
        summary.steps?.let { add("${numberFormat.format(it)}걸음") }
        summary.exerciseMinutes?.let { add("운동 ${it}분") }
        summary.caloriesKcal?.let { add("${numberFormat.format(it.toInt())}kcal") }
        summary.distanceMeters?.let { add("%.1fkm".format(Locale.KOREA, it / 1_000.0)) }
    }
    val secondaryMetrics = buildList {
        summary.sleepMinutes?.let { minutes ->
            add("수면 ${minutes / 60}시간 ${minutes % 60}분")
        }
        summary.averageHeartRate?.let { add("평균 심박 ${it}bpm") }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(12.dp),
        color = AppleBlue.copy(alpha = 0.08f),
        border = androidx.compose.foundation.BorderStroke(1.dp, AppleBlue.copy(alpha = 0.22f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = AppleBlue,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "삼성 헬스 요약",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Slate900,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "요약 접기" else "요약 펼치기",
                    tint = Slate700
                )
            }

            if (compactMetrics.isNotEmpty()) {
                Text(
                    text = compactMetrics.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Slate900
                )
            }
            if (secondaryMetrics.isNotEmpty()) {
                Text(
                    text = secondaryMetrics.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate700
                )
            }

            if (expanded) {
                HorizontalDivider(color = AppleBlue.copy(alpha = 0.18f))
                summary.exerciseMinutes?.let {
                    HealthSummaryDetailRow("운동", "${it}분 · ${summary.exerciseSessionCount}건")
                }
                summary.sleepMinutes?.let {
                    HealthSummaryDetailRow("수면", "${it / 60}시간 ${it % 60}분")
                }
                summary.steps?.let { HealthSummaryDetailRow("걸음 수", "${numberFormat.format(it)}걸음") }
                summary.caloriesKcal?.let {
                    HealthSummaryDetailRow("소모 칼로리", "${numberFormat.format(it.toInt())}kcal")
                }
                summary.distanceMeters?.let {
                    HealthSummaryDetailRow("이동 거리", "%.2fkm".format(Locale.KOREA, it / 1_000.0))
                }
                summary.averageHeartRate?.let { average ->
                    val range = if (summary.minHeartRate != null && summary.maxHeartRate != null) {
                        " · ${summary.minHeartRate}-${summary.maxHeartRate}bpm"
                    } else {
                        ""
                    }
                    HealthSummaryDetailRow("심박수", "평균 ${average}bpm$range")
                }
                Text(
                    text = "출처: 삼성 헬스",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate500,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun HealthSummaryDetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Slate700,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = Slate900
        )
    }
}
