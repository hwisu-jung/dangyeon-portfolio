package com.example.ui.screens.medication

import android.app.Application
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.YakSokTextField
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.Medication
import com.example.ui.theme.WarningColor
import com.example.worker.ReminderManager
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map

data class AiRequestFailure(
    val message: String,
    val retryable: Boolean
)

private fun Exception.toAiRequestFailure(fallbackMessage: String): AiRequestFailure {
    val backendError = this as? com.example.data.remote.BackendApiException
    return AiRequestFailure(
        message = message ?: fallbackMessage,
        retryable = backendError?.retryable ?: true
    )
}

class MedicationAddEditViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                MedicationAddEditViewModel(application)
            }
        }
    }

    private val accountContainer = application.container
    private val repository = accountContainer.medicationRepository
    
    var name by mutableStateOf("")
    var dosageText by mutableStateOf("")
    var dosageAmount by mutableStateOf("")
    var dosageUnit by mutableStateOf("mg")
    var timing by mutableStateOf("아침 식후")
    var hour by mutableStateOf(8)
    var minute by mutableStateOf(0)
    var memo by mutableStateOf("")
    var daysOfWeek by mutableStateOf(setOf(1, 2, 3, 4, 5, 6, 7))
    
    var alarmType by mutableStateOf("PUSH") // PUSH, FULL_SCREEN, or NONE
    
    private var medicationId: Long? = null

    val timingOptions = listOf("아침 식전", "아침 식후", "점심 식전", "점심 식후", "저녁 식전", "저녁 식후", "취침 전", "기타")

    private fun normalizeDosageUnit(rawUnit: String, rawAmount: String = ""): String {
        val value = "$rawUnit $rawAmount"
            .lowercase(java.util.Locale.ROOT)
            .replace(" ", "")

        return when {
            value.contains("mg") || value.contains("㎎") || value.contains("밀리그램") -> "mg"
            value.contains("ml") || value.contains("㎖") || value.contains("밀리리터") -> "ml"
            value.contains("정") || value.contains("tablet") || value.contains("tab") || value.contains("알") -> "정"
            else -> "정"
        }
    }

    private fun normalizeDosageAmount(rawAmount: String): String {
        return Regex("""\d+(?:[.,]\d+)?""")
            .find(rawAmount)
            ?.value
            ?.replace(',', '.')
            .orEmpty()
    }

    private fun applyOcrMedication(medication: Medication) {
        name = medication.name
        val rawAmount = medication.dosageText.substringBeforeLast(' ', medication.dosageText)
        val rawUnit = medication.dosageText.substringAfterLast(' ', "")
        dosageAmount = normalizeDosageAmount(rawAmount)
        dosageUnit = normalizeDosageUnit(rawUnit, medication.dosageText)
        timing = medication.timing.takeIf { it in timingOptions } ?: "기타"
        hour = medication.hour
        minute = medication.minute
        memo = medication.memo
    }

    fun loadMedication(id: Long) {
        if (id != -1L) {
            medicationId = id
            viewModelScope.launch {
                repository.getMedicationById(id)?.let {
                    name = it.name
                    dosageText = it.dosageText
                    val parts = it.dosageText.split(" ", limit = 2)
                    if (parts.size == 2) {
                        dosageAmount = parts[0]
                        dosageUnit = normalizeDosageUnit(parts[1], it.dosageText)
                    } else {
                        dosageAmount = it.dosageText.filter { c -> c.isDigit() || c == '.' }
                        dosageUnit = normalizeDosageUnit("", it.dosageText)
                    }
                    timing = it.timing
                    hour = it.hour
                    minute = it.minute
                    memo = it.memo
                    daysOfWeek = it.daysOfWeek.split(",").filter { s -> s.isNotBlank() }.mapNotNull { s -> s.toIntOrNull() }.toSet()
                    alarmType = it.alarmType
                }
            }
        }
    }

    fun saveMedication(onComplete: () -> Unit) {
        if (name.isBlank() || daysOfWeek.isEmpty()) return
        dosageText = if (dosageAmount.isNotBlank()) "$dosageAmount $dosageUnit" else ""
        viewModelScope.launch {
            val medication = Medication(
                id = medicationId ?: 0L,
                name = name,
                dosageText = dosageText,
                timing = timing,
                hour = hour,
                minute = minute,
                memo = memo,
                daysOfWeek = daysOfWeek.joinToString(","),
                alarmType = alarmType,
                active = true
            )
            val newId = if (medicationId == null || medicationId == -1L) {
                repository.insertMedication(medication)
            } else {
                repository.updateMedication(medication)
                medicationId!!
            }
            // Generate MedicationLog for today if it applies
            val todayDate = com.example.util.DateUtils.getCurrentDateString()
            val calendar = java.util.Calendar.getInstance()
            val todayDayOfWeek = calendar.get(java.util.Calendar.DAY_OF_WEEK)
            
            val logTime = String.format("%02d:%02d", hour, minute)
            val existing = repository.getLogsForDate(todayDate).firstOrNull()?.find { it.medicationId == newId }
            
            if (daysOfWeek.contains(todayDayOfWeek)) {
                if (existing == null) {
                    repository.insertLog(com.example.data.local.entity.MedicationLog(
                        medicationId = newId,
                        medicationName = name,
                        scheduledDate = todayDate,
                        scheduledTime = logTime,
                        taken = false
                    ))
                } else {
                    repository.updateLog(existing.copy(medicationName = name, scheduledTime = logTime))
                }
            } else {
                if (existing != null) {
                    repository.deleteLog(existing)
                }
            }
            
            // Replace any previous reminder, or leave it cancelled when notifications are disabled.
            ReminderManager.cancelReminder(application, newId, accountContainer.ownerUid)
            ReminderManager.scheduleMedicationReminder(application, medication.copy(id = newId), accountContainer.ownerUid)
            
            onComplete()
        }
    }
    
    fun updateTimeByTiming(t: String) {
        when (t) {
            "아침 식전" -> { hour = 7; minute = 0 }
            "아침 식후" -> { hour = 8; minute = 30 }
            "점심 식전" -> { hour = 11; minute = 30 }
            "점심 식후" -> { hour = 13; minute = 0 }
            "저녁 식전" -> { hour = 17; minute = 30 }
            "저녁 식후" -> { hour = 19; minute = 0 }
            "취침 전" -> { hour = 22; minute = 0 }
        }
    }
    
    fun deleteMedication(onComplete: () -> Unit) {
        medicationId?.let { id ->
            viewModelScope.launch {
                repository.deleteMedication(id)
                ReminderManager.cancelReminder(application, id, accountContainer.ownerUid)
                onComplete()
            }
        }
    }

    suspend fun performMultiOcr(
        uris: List<android.net.Uri>,
        context: android.content.Context,
        onComplete: () -> Unit
    ): AiRequestFailure? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            if (uris.size > 3) {
                return@withContext AiRequestFailure("이미지는 최대 3장까지 선택할 수 있습니다.", false)
            }
            com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
            val images = uris.mapNotNull { uri ->
                context.contentResolver.openInputStream(uri)?.use { input ->
                    android.graphics.BitmapFactory.decodeStream(input)?.let { bitmap ->
                        try {
                            com.example.data.remote.BackendApiClient.bitmapToJpeg(bitmap)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
            if (images.isEmpty()) {
                return@withContext AiRequestFailure("선택한 이미지를 읽을 수 없습니다.", false)
            }
            val candidates = com.example.data.remote.BackendApiClient
                .recognizeMedications(images)
            applyRecognizedCandidates(candidates, onComplete)
        } catch (error: Exception) {
            error.printStackTrace()
            error.toAiRequestFailure("처방전 인식 중 오류가 발생했습니다.")
        }
    }

    @Deprecated("Direct Gemini OCR is retained only until migration cleanup")
    suspend fun performLegacyMultiOcr(uris: List<android.net.Uri>, context: android.content.Context, onComplete: () -> Unit): String? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
                val allExtractedText = java.lang.StringBuilder()
                for (uri in uris) {
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val bitmap = android.graphics.BitmapFactory.decodeStream(inputStream)
                    inputStream?.close()
                    if (bitmap != null) {
                        val text = com.example.util.OcrHelper.extractTextFromBitmap(bitmap)
                        allExtractedText.append(text).append("\n")
                        bitmap.recycle() // Memory clear immediately
                    }
                }
                
                var extractedText = allExtractedText.toString()
                if (extractedText.isBlank()) return@withContext "이미지들에서 텍스트를 찾을 수 없습니다."
                
                // Truncate if too large to prevent OOM
                if (extractedText.length > 500) {
                    extractedText = extractedText.substring(0, 500) + "..."
                }
                
                val prompt = """약 봉투 텍스트: [$extractedText]
약품 목록만 추출하여 아래 JSON 배열로 응답하세요. dosageUnit은 반드시 mg, ml, 정 중 하나만 사용하세요. 다른 말 금지.
[
  {
    "name": "약 이름",
    "dosageAmount": "숫자",
    "dosageUnit": "단위",
    "timing": "아침 식후 등"
  }
]""".trimIndent()

                val jsonText = com.example.data.ai.GeminiApiClient.generateStructured(
                    prompt = prompt,
                    schema = com.example.data.ai.GeminiSchemas.medicationList
                )
                
                // JSON Parsing
                if (jsonText != null) {
                    var cleanJson = jsonText.replace(Regex("```json\\s*"), "").replace(Regex("```\\s*"), "").trim()
                    cleanJson = cleanJson.replace("\\'", "'")
                    cleanJson = cleanJson.replace("\\n", " ")
                    
                    val startIdx = cleanJson.indexOfFirst { it == '[' || it == '{' }
                    val endIdx = cleanJson.indexOfLast { it == ']' || it == '}' }
                    if (startIdx != -1 && endIdx != -1 && startIdx < endIdx) {
                        cleanJson = cleanJson.substring(startIdx, endIdx + 1)
                    }
                    
                    var parsedSuccess = false
                    val parsedMedications = mutableListOf<com.example.data.local.entity.Medication>()
                    
                    try {
                        val jsonArray = kotlinx.serialization.json.Json { 
                            ignoreUnknownKeys = true
                            isLenient = true
                        }.parseToJsonElement(cleanJson).let {
                            if (it is kotlinx.serialization.json.JsonArray) it else if (it is kotlinx.serialization.json.JsonObject) kotlinx.serialization.json.JsonArray(listOf(it)) else null
                        }
                        
                        if (jsonArray != null) {
                            for (item in jsonArray) {
                                val jsonObj = item as? kotlinx.serialization.json.JsonObject ?: continue
                                val n = jsonObj["name"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: ""
                                val rawAmount = jsonObj["dosageAmount"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: ""
                                val rawUnit = jsonObj["dosageUnit"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: "정"
                                val da = normalizeDosageAmount(rawAmount)
                                val du = normalizeDosageUnit(rawUnit, rawAmount)
                                val dt = if (da.isNotBlank()) "$da $du" else ""
                                val t = jsonObj["timing"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: "아침 식후"
                                
                                var h = 8; var m = 30
                                when (t) {
                                    "아침 식전" -> { h = 7; m = 0 }
                                    "아침 식후" -> { h = 8; m = 30 }
                                    "점심 식전" -> { h = 11; m = 30 }
                                    "점심 식후" -> { h = 13; m = 0 }
                                    "저녁 식전" -> { h = 17; m = 30 }
                                    "저녁 식후" -> { h = 18; m = 30 }
                                    "취침 전" -> { h = 21; m = 0 }
                                }
                                
                                if (n.isNotBlank()) {
                                    parsedMedications.add(
                                        com.example.data.local.entity.Medication(
                                            name = n,
                                            dosageText = dt,
                                            timing = t,
                                            hour = h,
                                            minute = m,
                                            active = true
                                        )
                                    )
                                }
                            }
                            parsedSuccess = parsedMedications.isNotEmpty()
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    
                    if (parsedSuccess) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            applyOcrMedication(parsedMedications.first())
                            val message = if (parsedMedications.size > 1) {
                                "${parsedMedications.size}개가 인식되었습니다. 첫 번째 약부터 확인 후 등록해 주세요."
                            } else {
                                "인식 결과를 불러왔습니다. 내용을 확인한 뒤 저장해 주세요."
                            }
                            Toast.makeText(application, message, Toast.LENGTH_LONG).show()
                            onComplete()
                        }
                        return@withContext null
                    } else {
                        return@withContext "텍스트에서 약품 정보를 추출하지 못했습니다."
                    }
                } else {
                    return@withContext "AI 응답을 받지 못했습니다."
                }
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext e.message ?: "OCR 처리 중 오류 발생"
            }
        }
    }

    suspend fun performOcr(
        bitmap: android.graphics.Bitmap,
        onComplete: () -> Unit
    ): AiRequestFailure? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
            val images = listOf(
                com.example.data.remote.BackendApiClient.bitmapToJpeg(bitmap)
            )
            val candidates = com.example.data.remote.BackendApiClient
                .recognizeMedications(images)
            applyRecognizedCandidates(candidates, onComplete)
        } catch (error: Exception) {
            error.printStackTrace()
            error.toAiRequestFailure("처방전 인식 중 오류가 발생했습니다.")
        }
    }

    private suspend fun applyRecognizedCandidates(
        candidates: List<com.example.data.remote.BackendMedicationCandidate>,
        onComplete: () -> Unit
    ): AiRequestFailure? {
        val medications = candidates.mapNotNull(::candidateToMedication)
        if (medications.isEmpty()) {
            return AiRequestFailure("이미지에서 약품 정보를 찾지 못했습니다.", false)
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            applyOcrMedication(medications.first())
            val message = if (medications.size > 1) {
                "${medications.size}개가 인식되었습니다. 첫 번째 약부터 확인 후 등록해 주세요."
            } else {
                "인식 결과를 불러왔습니다. 내용을 확인한 뒤 저장해 주세요."
            }
            Toast.makeText(application, message, Toast.LENGTH_LONG).show()
            onComplete()
        }
        return null
    }

    private fun candidateToMedication(
        candidate: com.example.data.remote.BackendMedicationCandidate
    ): Medication? {
        val name = candidate.name.trim()
        if (name.isBlank()) return null
        val amount = normalizeDosageAmount(candidate.dosageAmount)
        val unit = normalizeDosageUnit(candidate.dosageUnit, candidate.dosageAmount)
        val dosageText = if (amount.isNotBlank()) "$amount $unit" else ""
        val timing = candidate.timing.trim().ifBlank { "아침 식후" }
        val (hour, minute) = when (timing) {
            "아침 식전" -> 7 to 0
            "아침 식후" -> 8 to 30
            "점심 식전" -> 11 to 30
            "점심 식후" -> 13 to 0
            "저녁 식전" -> 17 to 30
            "저녁 식후" -> 19 to 0
            "취침 전" -> 22 to 0
            else -> 8 to 30
        }
        return Medication(
            name = name,
            dosageText = dosageText,
            timing = timing,
            hour = hour,
            minute = minute,
            memo = "",
            daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7).joinToString(","),
            alarmType = "PUSH",
            active = true
        )
    }

    @Deprecated("Direct Gemini OCR is retained only until migration cleanup")
    suspend fun performLegacyOcr(bitmap: android.graphics.Bitmap, onComplete: () -> Unit): String? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
                val extractedText = com.example.util.OcrHelper.extractTextFromBitmap(bitmap)
                if (extractedText.isBlank()) return@withContext "이미지에서 텍스트를 찾을 수 없습니다."
                
                // [화이트박스/경곗값 테스트 조치] OCR 텍스트가 비정상적으로 길 경우 토큰 초과 및 OOM 방지
                val safeExtractedText = if (extractedText.length > 300) {
                    extractedText.substring(0, 300) + "..."
                } else {
                    extractedText
                }

                val prompt = """
약 봉투 텍스트: [$safeExtractedText]
약품 목록만 추출하여 아래 JSON 배열로 응답하세요. dosageUnit은 반드시 mg, ml, 정 중 하나만 사용하세요. 다른 말 금지.
[
  {
    "name": "약 이름",
    "dosageAmount": "숫자",
    "dosageUnit": "단위",
    "timing": "아침 식후 등"
  }
]
""".trimIndent()

                val jsonText = com.example.data.ai.GeminiApiClient.generateStructured(
                    prompt = prompt,
                    schema = com.example.data.ai.GeminiSchemas.medicationList
                )
                
                
                if (jsonText != null) {
                    var cleanJson = jsonText.replace(Regex("```json\\s*"), "").replace(Regex("```\\s*"), "").trim()
                    cleanJson = cleanJson.replace("\\'", "'")
                    cleanJson = cleanJson.replace("\\n", " ")
                    
                    val startIdx = cleanJson.indexOfFirst { it == '[' || it == '{' }
                    val endIdx = cleanJson.indexOfLast { it == ']' || it == '}' }
                    if (startIdx != -1 && endIdx != -1 && startIdx < endIdx) {
                        cleanJson = cleanJson.substring(startIdx, endIdx + 1)
                    }
                    
                    var parsedSuccess = false
                    val parsedMedications = mutableListOf<Medication>()
                    
                    try {
                        val jsonArray = kotlinx.serialization.json.Json { 
                            ignoreUnknownKeys = true
                            isLenient = true
                        }.parseToJsonElement(cleanJson).let {
                            if (it is kotlinx.serialization.json.JsonArray) it else if (it is kotlinx.serialization.json.JsonObject) kotlinx.serialization.json.JsonArray(listOf(it)) else null
                        }
                        if (jsonArray != null) {
                            for (item in jsonArray) {
                                val jsonObj = item as? kotlinx.serialization.json.JsonObject ?: continue
                                val n = jsonObj["name"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: ""
                                val rawAmount = jsonObj["dosageAmount"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: ""
                                val rawUnit = jsonObj["dosageUnit"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: "정"
                                val da = normalizeDosageAmount(rawAmount)
                                val du = normalizeDosageUnit(rawUnit, rawAmount)
                                val dt = if (da.isNotBlank()) "$da $du" else ""
                                val t = jsonObj["timing"]?.let { if (it is kotlinx.serialization.json.JsonPrimitive) it.content else null } ?: "아침 식후"
                                
                                var h = 8; var m = 30
                                when (t) {
                                    "아침 식전" -> { h = 7; m = 0 }
                                    "아침 식후" -> { h = 8; m = 30 }
                                    "점심 식전" -> { h = 11; m = 30 }
                                    "점심 식후" -> { h = 13; m = 0 }
                                    "저녁 식전" -> { h = 17; m = 30 }
                                    "저녁 식후" -> { h = 19; m = 0 }
                                    "취침 전" -> { h = 22; m = 0 }
                                }
                                val medication = Medication(
                                    name = n.ifBlank { "알 수 없는 약" },
                                    dosageText = dt,
                                    timing = t,
                                    hour = h,
                                    minute = m,
                                    memo = "",
                                    daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7).joinToString(","),
                                    alarmType = "PUSH",
                                    active = true
                                )
                                parsedMedications.add(medication)
                            }
                            parsedSuccess = true
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    
                    if (!parsedSuccess || parsedMedications.isEmpty()) {
                        // Regex fallback parsing
                        try {
                            val names = Regex("\"name\"\\s*:\\s*\"([^\"]*)\"").findAll(cleanJson).map { it.groupValues[1] }.toList()
                            val dosageAmounts = Regex("\"dosageAmount\"\\s*:\\s*\"([^\"]*)\"").findAll(cleanJson).map { it.groupValues[1] }.toList()
                            val dosageUnits = Regex("\"dosageUnit\"\\s*:\\s*\"([^\"]*)\"").findAll(cleanJson).map { it.groupValues[1] }.toList()
                            val timings = Regex("\"timing\"\\s*:\\s*\"([^\"]*)\"").findAll(cleanJson).map { it.groupValues[1] }.toList()
                            
                            val count = maxOf(names.size, dosageAmounts.size, dosageUnits.size, timings.size)
                            if (count > 0) {
                                parsedMedications.clear()
                                for (i in 0 until count) {
                                    val n = names.getOrNull(i) ?: "알 수 없는 약"
                                    val rawAmount = dosageAmounts.getOrNull(i) ?: ""
                                    val rawUnit = dosageUnits.getOrNull(i) ?: "정"
                                    val da = normalizeDosageAmount(rawAmount)
                                    val du = normalizeDosageUnit(rawUnit, rawAmount)
                                    val dt = if (da.isNotBlank()) "$da $du" else ""
                                    val t = timings.getOrNull(i) ?: "아침 식후"
                                    
                                    var h = 8; var m = 30
                                    when (t) {
                                        "아침 식전" -> { h = 7; m = 0 }
                                        "아침 식후" -> { h = 8; m = 30 }
                                        "점심 식전" -> { h = 11; m = 30 }
                                        "점심 식후" -> { h = 13; m = 0 }
                                        "저녁 식전" -> { h = 17; m = 30 }
                                        "저녁 식후" -> { h = 19; m = 0 }
                                        "취침 전" -> { h = 22; m = 0 }
                                    }
                                    parsedMedications.add(Medication(
                                        name = n,
                                        dosageText = dt,
                                        timing = t,
                                        hour = h,
                                        minute = m,
                                        memo = "",
                                        daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7).joinToString(","),
                                        alarmType = "PUSH",
                                        active = true
                                    ))
                                }
                                parsedSuccess = true
                            }
                        } catch(e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    
                    if (parsedSuccess && parsedMedications.isNotEmpty()) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            applyOcrMedication(parsedMedications.first())
                            val message = if (parsedMedications.size > 1) {
                                "${parsedMedications.size}개가 인식되었습니다. 첫 번째 약부터 확인 후 등록해 주세요."
                            } else {
                                "인식 결과를 불러왔습니다. 내용을 확인한 뒤 저장해 주세요."
                            }
                            Toast.makeText(application, message, Toast.LENGTH_LONG).show()
                            onComplete()
                        }
                        return@withContext null
                    } else {
                        return@withContext "응답 형식을 파싱할 수 없습니다."
                    }
                }
                return@withContext "API 응답이 비어있습니다."
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext e.message ?: "알 수 없는 오류가 발생했습니다."
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicationAddEditScreen(
    medicationId: Long = -1L,
    onNavigateBack: () -> Unit,
    onNavigateToSettings: () -> Unit = {},
    viewModel: MedicationAddEditViewModel = viewModel(factory = MedicationAddEditViewModel.Factory)
) {
    LaunchedEffect(medicationId) {
        viewModel.loadMedication(medicationId)
    }
    
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showSaveConfirmDialog by remember { mutableStateOf(false) }
    var showOcrDialog by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var timingMenuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("약 등록/수정", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기", tint = Slate900)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showOcrDialog = true }) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "OCR 입력", tint = Slate900)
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
                    onClick = { showSaveConfirmDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(48.dp),
                    enabled = viewModel.name.isNotBlank() && viewModel.daysOfWeek.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("저장하기", style = MaterialTheme.typography.titleMedium)
                }
            }
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            YakSokTextField(
                value = viewModel.name,
                onValueChange = { viewModel.name = it },
                label = "약 이름",
                modifier = Modifier.fillMaxWidth(),
                fieldHeight = 54.dp,
                singleLine = true
            )

            Column {
                Text(
                    "복용량",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = Slate700,
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    YakSokTextField(
                        value = viewModel.dosageAmount,
                        onValueChange = { viewModel.dosageAmount = it },
                        modifier = Modifier.weight(1f),
                        fieldHeight = 54.dp,
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val units = listOf("mg", "ml", "정")
                        units.forEach { unit ->
                            val isSelected = viewModel.dosageUnit == unit
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) AppleBlue.copy(alpha = 0.1f) else Slate50)
                                    .border(
                                        1.dp,
                                        if (isSelected) AppleBlue else Slate200,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { viewModel.dosageUnit = unit },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (unit == "ml") "mL" else unit,
                                    color = if (isSelected) AppleBlue else Slate500,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            ExposedDropdownMenuBox(
                expanded = timingMenuExpanded,
                onExpandedChange = { timingMenuExpanded = it }
            ) {
                YakSokTextField(
                    value = viewModel.timing,
                    onValueChange = {},
                    readOnly = true,
                    label = "복용 타이밍",
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = timingMenuExpanded) },
                    fieldHeight = 54.dp,
                    modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryEditable, enabled = true).fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = timingMenuExpanded,
                    onDismissRequest = { timingMenuExpanded = false }
                ) {
                    viewModel.timingOptions.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                viewModel.timing = option
                                viewModel.updateTimeByTiming(option)
                                timingMenuExpanded = false
                            }
                        )
                    }
                }
            }

            // Day of week selection
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "복용 요일",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = Slate700,
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val days = listOf(1 to "일", 2 to "월", 3 to "화", 4 to "수", 5 to "목", 6 to "금", 7 to "토")
                    days.forEach { (value, label) ->
                        val isSelected = viewModel.daysOfWeek.contains(value)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) AppleBlue else Slate50)
                                .then(
                                    if (!isSelected) Modifier.border(1.dp, Slate200, CircleShape) else Modifier
                                )
                                .clickable {
                                    val current = viewModel.daysOfWeek.toMutableSet()
                                    if (isSelected) current.remove(value) else current.add(value)
                                    viewModel.daysOfWeek = current
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.White else Slate500,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "알림 방식",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = Slate700,
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.alarmType = "PUSH" },
                        modifier = Modifier.weight(1f).height(44.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (viewModel.alarmType == "PUSH") Slate100 else Color.Transparent,
                            contentColor = if (viewModel.alarmType == "PUSH") AppleBlue else Slate500
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (viewModel.alarmType == "PUSH") AppleBlue else Slate200),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("푸시 알림", fontSize = 13.sp, maxLines = 1, fontWeight = if (viewModel.alarmType == "PUSH") FontWeight.Bold else FontWeight.Normal)
                    }
                    OutlinedButton(
                        onClick = { viewModel.alarmType = "FULL_SCREEN" },
                        modifier = Modifier.weight(1f).height(44.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (viewModel.alarmType == "FULL_SCREEN") Slate100 else Color.Transparent,
                            contentColor = if (viewModel.alarmType == "FULL_SCREEN") AppleBlue else Slate500
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (viewModel.alarmType == "FULL_SCREEN") AppleBlue else Slate200),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("전면 화면 알람", fontSize = 13.sp, maxLines = 1, fontWeight = if (viewModel.alarmType == "FULL_SCREEN") FontWeight.Bold else FontWeight.Normal)
                    }
                    OutlinedButton(
                        onClick = { viewModel.alarmType = "NONE" },
                        modifier = Modifier.weight(1f).height(44.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (viewModel.alarmType == "NONE") Slate100 else Color.Transparent,
                            contentColor = if (viewModel.alarmType == "NONE") AppleBlue else Slate500
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (viewModel.alarmType == "NONE") AppleBlue else Slate200),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Text("알림 끄기", fontSize = 13.sp, maxLines = 1, fontWeight = if (viewModel.alarmType == "NONE") FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }

            val context = androidx.compose.ui.platform.LocalContext.current
            val timePickerInteractionSource = remember { MutableInteractionSource() }
            Box(modifier = Modifier.fillMaxWidth()) {
                YakSokTextField(
                    value = String.format("%02d:%02d", viewModel.hour, viewModel.minute),
                    onValueChange = {},
                    readOnly = true,
                    enabled = viewModel.alarmType != "NONE",
                    label = "알림 시간",
                    leadingIcon = {
                        Icon(
                            Icons.Default.AccessTime,
                            contentDescription = null,
                            tint = if (viewModel.alarmType == "NONE") Slate200 else Slate400
                        )
                    },
                    fieldHeight = 54.dp,
                    disabledContainerColor = if (viewModel.alarmType == "NONE") Slate200.copy(alpha = 0.75f) else Slate50,
                    disabledTextColor = if (viewModel.alarmType == "NONE") Slate400.copy(alpha = 0.6f) else Slate900,
                    modifier = Modifier.fillMaxWidth()
                )

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = timePickerInteractionSource,
                            indication = null,
                            enabled = viewModel.alarmType != "NONE"
                        ) {
                            android.app.TimePickerDialog(
                                context,
                                com.example.R.style.ThemeOverlay_MyApplication_TimePicker,
                                { _, hourOfDay, minute ->
                                    viewModel.hour = hourOfDay
                                    viewModel.minute = minute
                                },
                                viewModel.hour,
                                viewModel.minute,
                                false
                            ).show()
                        }
                )
            }

            YakSokTextField(
                value = viewModel.memo,
                onValueChange = { viewModel.memo = it },
                label = "상세 메모",
                modifier = Modifier.fillMaxWidth(),
                fieldHeight = 54.dp,
                maxLines = 2,
                singleLine = false
            )

            if (medicationId != -1L) {
                OutlinedButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE53935)),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF9A9A)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("삭제하기")
                }
            }
        }

        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                containerColor = Color.White,
                title = { Text("약 삭제") },
                text = { Text("이 약을 정말 삭제하시겠습니까?") },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteDialog = false
                        viewModel.deleteMedication(onNavigateBack)
                    }) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) {
                        Text("취소")
                    }
                }
            )
        }

        if (showSaveConfirmDialog) {
            val dosageSummary = viewModel.dosageAmount
                .takeIf { it.isNotBlank() }
                ?.let { "$it ${if (viewModel.dosageUnit == "ml") "mL" else viewModel.dosageUnit}" }
                ?: "입력 안 함"
            val alarmTypeSummary = when (viewModel.alarmType) {
                "FULL_SCREEN" -> "전면 화면 알람"
                "NONE" -> "알림 끄기"
                else -> "푸시 알림"
            }
            AlertDialog(
                onDismissRequest = { showSaveConfirmDialog = false },
                containerColor = Color.White,
                title = { Text(if (medicationId == -1L) "약 등록 전 확인" else "약 정보 수정 전 확인") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("아래 정보가 실제 약 봉투 및 처방 내용과 일치하는지 확인해 주세요.")
                        HorizontalDivider(color = Slate200)
                        Text("약 이름  ${viewModel.name}", fontWeight = FontWeight.Bold, color = Slate900)
                        Text("복용량  $dosageSummary", color = Slate700)
                        Text("복용 시점  ${viewModel.timing}", color = Slate700)
                        Text("알림 방식  $alarmTypeSummary", color = Slate700)
                        if (viewModel.alarmType != "NONE") {
                            Text("알림 시간  ${String.format("%02d:%02d", viewModel.hour, viewModel.minute)}", color = Slate700)
                        }
                        Text(
                            "OCR로 입력된 정보는 오류가 있을 수 있으므로 확인 후 확정해 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = WarningColor
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showSaveConfirmDialog = false
                        viewModel.saveMedication(onNavigateBack)
                    }) {
                        Text(if (medicationId == -1L) "확인하고 등록" else "확인하고 수정", color = AppleBlue, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSaveConfirmDialog = false }) {
                        Text("다시 확인")
                    }
                }
            )
        }

        var isOcrLoading by remember { mutableStateOf(false) }
        val isGeminiReady = com.example.data.remote.BackendApiClient.isConfigured()
        var ocrFailure by remember { mutableStateOf<AiRequestFailure?>(null) }
        var lastBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
        var pendingAiTransfer by remember { mutableStateOf<(() -> Unit)?>(null) }
        
        val contextForOcr = androidx.compose.ui.platform.LocalContext.current
        val appForOcr = contextForOcr.applicationContext as com.example.YakSokApplication

        val processBitmap: (android.graphics.Bitmap) -> Unit = { bitmap ->
            lastBitmap = bitmap
            if (!isGeminiReady) {
                android.widget.Toast.makeText(contextForOcr, com.example.data.remote.BackendApiClient.configurationMessage(), android.widget.Toast.LENGTH_LONG).show()
            } else {
                pendingAiTransfer = {
                    isOcrLoading = true
                    viewModel.viewModelScope.launch {
                        val failure = viewModel.performOcr(bitmap) { }
                        isOcrLoading = false
                        if (failure != null) {
                            ocrFailure = failure
                        }
                    }
                }
            }
        }

        val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val bitmap = result.data?.extras?.get("data") as? android.graphics.Bitmap
            bitmap?.let { processBitmap(it) }
        }

        val context = androidx.compose.ui.platform.LocalContext.current
        val galleryLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()
        ) { uris ->
            if (uris.isNotEmpty()) {
                lastBitmap = null
                if (!isGeminiReady) {
                    android.widget.Toast.makeText(contextForOcr, com.example.data.remote.BackendApiClient.configurationMessage(), android.widget.Toast.LENGTH_LONG).show()
                } else {
                    pendingAiTransfer = {
                        isOcrLoading = true
                        viewModel.viewModelScope.launch {
                            val failure = viewModel.performMultiOcr(uris, contextForOcr) { }
                            isOcrLoading = false
                            if (failure != null) {
                                ocrFailure = failure
                            }
                        }
                    }
                }
            }
        }
        
        pendingAiTransfer?.let { transfer ->
            com.example.ui.components.AiTransferConsentDialog(
                purpose = com.example.ui.components.AiTransferPurpose.PRESCRIPTION,
                onConfirm = {
                    pendingAiTransfer = null
                    transfer()
                },
                onDismiss = { pendingAiTransfer = null }
            )
        }

        if (showOcrDialog) {
            AlertDialog(
                onDismissRequest = { showOcrDialog = false },
                containerColor = Color.White,
                title = { Text("약 봉투 스캔", fontWeight = FontWeight.Bold, color = Slate900) },
                text = {
                    Column {
                        Text(
                            "카메라 또는 갤러리에서 약 봉투를 선택하여 약 정보를 자동으로 입력합니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate700
                        )
                        
                        if (!isGeminiReady) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFF1F5F9), RoundedCornerShape(8.dp))
                                    .padding(12.dp)
                            ) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.SmartToy, contentDescription = null, tint = AppleBlue, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("AI 서버 설정 필요", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, color = Slate900)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("AI 서버 주소가 설정되어야 약 봉투 이미지를 분석할 수 있습니다.", style = MaterialTheme.typography.bodySmall, color = Slate600)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isGeminiReady) {
                            Text("AI 서버 설정 필요", color = WarningColor, style = MaterialTheme.typography.labelMedium)
                        } else {
                            TextButton(onClick = {
                                showOcrDialog = false
                                galleryLauncher.launch("image/*")
                            }) {
                                Text("갤러리", color = AppleBlue, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = {
                                showOcrDialog = false
                                val intent = android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                                cameraLauncher.launch(intent)
                            }) {
                                Text("촬영하기", color = AppleBlue, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showOcrDialog = false }) {
                        Text("취소", color = Slate500)
                    }
                }
            )
        }
        if (isOcrLoading) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("정보 분석 중...") },
                text = {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        CircularProgressIndicator(color = AppleBlue)
                    }
                },
                confirmButton = {}
            )
        }

        if (ocrFailure != null) {
            AlertDialog(
                onDismissRequest = { ocrFailure = null },
                title = { Text("약 봉투 인식 안내") },
                text = { 
                    androidx.compose.foundation.layout.Column {
                        Text("이미지 분석 중 문제가 발생했습니다.")
                        androidx.compose.foundation.layout.Spacer(modifier = androidx.compose.ui.Modifier.height(8.dp))
                        Text(
                            text = "상세 원인: ${ocrFailure?.message ?: "알 수 없는 오류"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        androidx.compose.foundation.layout.Spacer(modifier = androidx.compose.ui.Modifier.height(16.dp))
                        Text(
                            if (ocrFailure?.retryable == true) {
                                "사진 상태와 네트워크 연결을 확인한 뒤 잠시 후 다시 시도해 주세요."
                            } else {
                                "AI 기능을 사용할 수 없어도 약 정보는 직접 입력할 수 있습니다."
                            }
                        )
                    }
                },
                confirmButton = {
                    if (ocrFailure?.retryable == true && lastBitmap != null) {
                    TextButton(onClick = { 
                        val bitmapToRetry = lastBitmap
                        ocrFailure = null
                        if (bitmapToRetry != null) {
                            processBitmap(bitmapToRetry)
                        }
                    }) {
                         Text("재시도")
                    }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { ocrFailure = null }) {
                        Text("취소")
                    }
                }
            )
        }
    }
    
}
