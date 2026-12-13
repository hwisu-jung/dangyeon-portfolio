package com.example.ui.screens.glucose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.YakSokTextField
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.GlucoseRecord
import com.example.util.DateUtils
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Mic

class GlucoseAddEditViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                GlucoseAddEditViewModel(application)
            }
        }
    }

    private val repository = application.container.glucoseRepository
    
    var date by mutableStateOf(DateUtils.getCurrentDateString())
    var time by mutableStateOf(DateUtils.getCurrentTimeString())
    var glucoseValue by mutableStateOf("")
    var measurementType by mutableStateOf("공복")
    var mealType by mutableStateOf("아침")
    var mealMemo by mutableStateOf("")
    var mealPhotoBase64 by mutableStateOf<String?>(null)
    var medicationTakenRelated by mutableStateOf(false)
    var memo by mutableStateOf("")
    
    var showAbnormalGlucoseDialog by mutableStateOf(false)
    var pendingOcrGlucose by mutableStateOf("")
    
    suspend fun performGlucoseOcr(bitmap: android.graphics.Bitmap): String? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
                val text = com.example.util.OcrHelper.extractTextFromBitmap(bitmap)
                val numbers = Regex("\\d+").findAll(text).map { it.value.toInt() }.toList()
                val glucose = numbers.find { it in 10..900 }
                if (glucose != null) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        if (glucose < 50 || glucose > 300) {
                            pendingOcrGlucose = glucose.toString()
                            showAbnormalGlucoseDialog = true
                        } else {
                            glucoseValue = glucose.toString()
                        }
                    }
                    return@withContext null
                }
                return@withContext "혈당 수치를 인식할 수 없습니다. 다시 촬영해주세요."
            } catch(e: Exception) {
                return@withContext e.message
            }
        }
    }
    
    private var recordId: Long? = null

    val measurementTypes = listOf("공복", "식전", "식후 2시간", "취침 전", "기타")
    val mealTypes = listOf("아침", "점심", "저녁", "간식", "기타")

    fun loadRecord(id: Long) {
        if (id != -1L) {
            recordId = id
            viewModelScope.launch {
                repository.getRecordById(id)?.let {
                    date = it.date
                    time = it.time
                    glucoseValue = it.glucoseValue.toString()
                    measurementType = it.measurementType
                    mealType = it.mealType
                    mealMemo = it.mealMemo
                    mealPhotoBase64 = it.mealPhotoBase64
                    medicationTakenRelated = it.medicationTakenRelated
                    memo = it.memo
                }
            }
        }
    }

    fun saveRecord(onComplete: () -> Unit) {
        val value = glucoseValue.toIntOrNull()
        if (value == null || value <= 0) return
        
        viewModelScope.launch {
            val record = GlucoseRecord(
                id = recordId ?: 0L,
                date = date,
                time = time,
                glucoseValue = value,
                measurementType = measurementType,
                mealType = mealType,
                mealMemo = mealMemo,
                mealPhotoBase64 = mealPhotoBase64,
                medicationTakenRelated = medicationTakenRelated,
                memo = memo
            )
            if (recordId == null || recordId == -1L) {
                repository.insertRecord(record)
            } else {
                repository.updateRecord(record)
            }
            onComplete()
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
fun GlucoseAddEditScreen(
    recordId: Long = -1L,
    onNavigateBack: () -> Unit,
    viewModel: GlucoseAddEditViewModel = viewModel(factory = GlucoseAddEditViewModel.Factory)
) {
    LaunchedEffect(recordId) {
        viewModel.loadRecord(recordId)
    }
    
    var showDeleteDialog by remember { mutableStateOf(false) }
    var measurementExpanded by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("혈당 기록 추가/수정", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기", tint = Slate900)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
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
                    enabled = viewModel.glucoseValue.isNotBlank() && (viewModel.glucoseValue.toIntOrNull() ?: 0) > 0,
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(modifier = Modifier.weight(1f).clickable {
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
                        label = "측정일",
                        readOnly = true,
                        enabled = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Box(modifier = Modifier.weight(1f).clickable {
                    val parts = viewModel.time.split(":")
                    val h = parts.getOrNull(0)?.toIntOrNull() ?: 12
                    val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    android.app.TimePickerDialog(
                        context,
                        { _, hourOfDay, minute ->
                            viewModel.time = String.format("%02d:%02d", hourOfDay, minute)
                        },
                        h,
                        m,
                        false
                    ).show()
                }) {
                    YakSokTextField(
                        value = viewModel.time,
                        onValueChange = {},
                        label = "측정시간",
                        readOnly = true,
                        enabled = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            val speechRecognizerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == android.app.Activity.RESULT_OK) {
                    val data = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                    if (!data.isNullOrEmpty()) {
                        val spokenText = data[0]
                        val numbers = Regex("\\d+").findAll(spokenText).map { it.value }.toList()
                        if (numbers.isNotEmpty()) {
                             viewModel.glucoseValue = numbers.first()
                             android.widget.Toast.makeText(context, "혈당 수치가 입력되었습니다.", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                             viewModel.memo = (viewModel.memo + " " + spokenText).trim()
                             android.widget.Toast.makeText(context, "메모에 내용이 추가되었습니다.", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            val ocrCameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val bitmap = result.data?.extras?.get("data") as? android.graphics.Bitmap
                bitmap?.let { 
                    viewModel.viewModelScope.launch {
                        val error = viewModel.performGlucoseOcr(it)
                        if (error != null) {
                            android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f)) {
                    YakSokTextField(
                        value = viewModel.glucoseValue,
                        onValueChange = { 
                            if (it.isEmpty() || it.all { char -> char.isDigit() }) {
                                viewModel.glucoseValue = it
                            }
                        },
                        label = "혈당 (mg/dL)",
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            val intent = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                            ocrCameraLauncher.launch(intent)
                        },
                        modifier = Modifier.size(54.dp).background(AppleBlue.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "혈당 기기 OCR 스캔", tint = AppleBlue)
                    }
                    IconButton(
                        onClick = {
                            val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                                putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "혈당 수치를 말해주세요")
                            }
                            try {
                                speechRecognizerLauncher.launch(intent)
                            } catch (e: Exception) {
                                android.widget.Toast.makeText(context, "음성 인식 기능을 사용할 수 없습니다.", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.size(54.dp).background(AppleBlue.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                    ) {
                        Icon(androidx.compose.material.icons.Icons.Default.Mic, contentDescription = "음성 입력", tint = AppleBlue)
                    }
                }
            }
            
            if (viewModel.showAbnormalGlucoseDialog) {
                AlertDialog(
                    onDismissRequest = { viewModel.showAbnormalGlucoseDialog = false },
                    title = { Text("비정상적인 혈당 수치 확인", color = WarningColor) },
                    text = { Text("OCR로 인식된 혈당 수치(${viewModel.pendingOcrGlucose})가 정상 범위를 벗어나 있습니다. 이 수치가 맞습니까?") },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.glucoseValue = viewModel.pendingOcrGlucose
                            viewModel.showAbnormalGlucoseDialog = false
                        }) {
                            Text("예, 맞습니다")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.showAbnormalGlucoseDialog = false }) {
                            Text("다시 입력")
                        }
                    }
                )
            }

            ExposedDropdownMenuBox(
                expanded = measurementExpanded,
                onExpandedChange = { measurementExpanded = it }
            ) {
                YakSokTextField(
                    value = viewModel.measurementType,
                    onValueChange = {},
                    readOnly = true,
                    label = "측정 구분",
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = measurementExpanded) },
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = measurementExpanded,
                    onDismissRequest = { measurementExpanded = false }
                ) {
                    viewModel.measurementTypes.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                viewModel.measurementType = option
                                measurementExpanded = false
                            }
                        )
                    }
                }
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
                title = { Text("혈당 기록 삭제") },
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
    }
}
