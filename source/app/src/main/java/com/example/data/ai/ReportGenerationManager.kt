package com.example.data.ai

import android.content.Context
import android.util.Log
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import com.example.data.local.entity.ReportInsight
import com.example.data.repository.ReportRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

enum class ReportProgress {
    IDLE,
    CLASSIFICATION,
    ERROR
}

/**
 * 보존용 기존 온디바이스 Gemma 리포트 파이프라인.
 *
 * 새 리포트 경로는 [ReportGenerationManager]가 담당한다. 다음 버전에서 오프라인
 * 폴백이 필요할 때 재사용할 수 있도록 기존 구현을 삭제하지 않고 격리했다.
 */
object LegacyGemmaReportGenerationManager {
    private const val TAG = "ReportGenManager"
    private val reportMutex = Mutex()

    private val _generationProgress = MutableStateFlow(ReportProgress.IDLE)
    val generationProgress: StateFlow<ReportProgress> = _generationProgress.asStateFlow()

    private val _generationStep = MutableStateFlow(0)
    val generationStep: StateFlow<Int> = _generationStep.asStateFlow()

    private val _currentReport = MutableStateFlow<HealthReport?>(null)
    val currentReport: StateFlow<HealthReport?> = _currentReport.asStateFlow()

    val debugAgentLogs = MutableStateFlow("")
    private var successfulParseCount = 0
    private var levelMatchCount = 0
    private var generationStartTime = 0L
    private var totalRetries = 0

    private fun parseChoice(raw: String, options: List<String>): String? {
        val cleaned = raw.trim().lines().firstOrNull()?.trim() ?: return null
        return options
            .mapNotNull { opt -> cleaned.indexOf(opt).takeIf { it >= 0 }?.let { it to opt } }
            .minByOrNull { it.first }?.second
    }

    private suspend fun runClassification(
        instruction: String,
        prompt: String,
        options: List<String>,
        stepName: String,
        stepIndex: Int
    ): String? {
        _generationStep.value = stepIndex
        val startTime = System.currentTimeMillis()
        var temp = 0.1f
        var attempt = 1

        while (attempt <= 2) {
            val resultCatching = try {
                Result.success(GemmaInferenceProvider.runAgent(instruction, prompt, 20, temp))
            } catch (e: Exception) {
                Result.failure(e)
            }
            
            val elapsed = (System.currentTimeMillis() - startTime) / 1000.0

            if (resultCatching.isFailure) {
                val e = resultCatching.exceptionOrNull()
                debugAgentLogs.value += "[$stepIndex/8 $stepName] ${String.format("%.1f", elapsed)}초 | 시도$attempt 호출실패(${e?.javaClass?.simpleName}: ${e?.message})\n"
                totalRetries++
                if (elapsed < 0.1) {
                    throw IllegalStateException("Engine failed immediately: ${e?.message}", e)
                }
            } else {
                val raw = resultCatching.getOrThrow()
                val parsed = parseChoice(raw, options)
                if (parsed != null) {
                    successfulParseCount++
                    debugAgentLogs.value += "[$stepIndex/8 $stepName] ${String.format("%.1f", elapsed)}초 (프롬프트 ${prompt.length}자) | 모델=$parsed\n"
                    return parsed
                } else {
                    totalRetries++
                    debugAgentLogs.value += "[$stepIndex/8 $stepName] ${String.format("%.1f", elapsed)}초 | 파싱실패(원문: $raw)\n"
                }
            }
            attempt++
            temp = 0.05f
        }
        return null
    }

    private fun HealthLevel.label() = when(this) { HealthLevel.GOOD -> "양호"; HealthLevel.WATCH -> "주의"; HealthLevel.RISK -> "위험"; else -> "알수없음" }

    suspend fun generateReport(
        context: Context,
        medicationLogs: List<MedicationLog>,
        glucoseRecords: List<GlucoseRecord>,
        lifestyleRecords: List<LifestyleRecord>,
        reportRepo: ReportRepository,
        days: Int = 7
    ): HealthReport? {
        return withContext(Dispatchers.IO) {
            reportMutex.withLock {
                try {
                    _generationProgress.value = ReportProgress.CLASSIFICATION
                    _generationStep.value = 0
                    debugAgentLogs.value = "--- 리포트 생성 시작 ---\n"
                    successfulParseCount = 0
                    levelMatchCount = 0
                    totalRetries = 0
                    generationStartTime = System.currentTimeMillis()
                    
                    val isLoaded = GemmaInferenceProvider.initialize(context)
                    if (!isLoaded) {
                        debugAgentLogs.value += "[치명적] 엔진 초기화 실패. 리포트 생성 중단\n"
                        _generationProgress.value = ReportProgress.ERROR
                        return@withContext null
                    }
                    
                    // 1. Calculate base metrics
                    val fasting = glucoseRecords.filter { it.measurementType == "공복" }
                    val post = glucoseRecords.filter { it.measurementType.contains("식후") }
                    val avgFasting = fasting.map { it.glucoseValue }.average().toInt().takeIf { it != 0 } ?: 0
                    
                    val db = com.example.data.local.AppDatabase.getDatabase(context)
                    val cal = java.util.Calendar.getInstance()
                    val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    cal.add(java.util.Calendar.DAY_OF_YEAR, -days)
                    val endDateStr = dateFormat.format(cal.time)
                    cal.add(java.util.Calendar.DAY_OF_YEAR, -days)
                    val startDateStr = dateFormat.format(cal.time)
                    val prevGlucose = db.glucoseDao().getRecordsBetweenDates(startDateStr, endDateStr).first()
                    val prevMeds = db.medicationLogDao().getLogsBetweenDates(startDateStr, endDateStr).first()
                    
                    val prevAvgFasting = prevGlucose.filter { it.measurementType == "공복" }
                        .map { it.glucoseValue }.average().toInt().takeIf { it != 0 } ?: 0
                        
                    val fastingDirection = if (prevAvgFasting > 0 && avgFasting > 0) {
                        if (avgFasting > prevAvgFasting) TrendDirection.UP else if (avgFasting < prevAvgFasting) TrendDirection.DOWN else null
                    } else null
                    
                    val prevMedRate = if (prevMeds.isNotEmpty()) (prevMeds.count { it.taken } * 100) / prevMeds.size else 0
                    val currentMedRate = if (medicationLogs.isNotEmpty()) (medicationLogs.count { it.taken } * 100) / medicationLogs.size else 0
                    
                    val medDirection = if (prevMeds.isNotEmpty() && medicationLogs.isNotEmpty()) {
                        if (currentMedRate > prevMedRate) TrendDirection.UP else if (currentMedRate < prevMedRate) TrendDirection.DOWN else null
                    } else null

                    val avgPost = post.map { it.glucoseValue }.average().toInt().takeIf { it != 0 } ?: 0
                    val over130 = fasting.count { it.glucoseValue > 130 }
                    val over200 = post.count { it.glucoseValue > 200 }
                    val medsCount = medicationLogs.size
                    
                    val sleeps = lifestyleRecords.mapNotNull { it.sleepHours }
                    val avgSleep = sleeps.average().toFloat().takeIf { !it.isNaN() } ?: 0f
                    val stressLevelAvg = lifestyleRecords.mapNotNull { it.stressLevel }.average().toInt().takeIf { it != 0 } ?: 0
                    
                    val meals = lifestyleRecords.filter { it.mealContent.isNotBlank() }
                    val carbs = meals.count { it.mealContent.contains("밥") || it.mealContent.contains("빵") || it.mealContent.contains("면") }
                    val veggies = meals.count { it.mealContent.contains("채소") || it.mealContent.contains("샐러드") || it.mealContent.contains("야채") }
                    
                    // Rule-based levels
                    val ruleEndocrine = when {
                        avgFasting > 130 || avgPost > 200 || over130 > 3 -> HealthLevel.RISK
                        avgFasting > 100 || avgPost > 140 -> HealthLevel.WATCH
                        else -> HealthLevel.GOOD
                    }
                    val ruleSleep = when {
                        avgSleep < 5f || stressLevelAvg >= 4 -> HealthLevel.RISK
                        avgSleep < 6.5f || stressLevelAvg >= 3 -> HealthLevel.WATCH
                        else -> HealthLevel.GOOD
                    }
                    val ruleNutrition = when {
                        meals.isNotEmpty() && (carbs.toFloat() / meals.size > 0.7f) -> HealthLevel.RISK
                        meals.isNotEmpty() && veggies == 0 -> HealthLevel.WATCH
                        else -> HealthLevel.GOOD
                    }
                    
                    val endocrineData = "평균 공복혈당 ${avgFasting}mg/dL (130 초과 ${over130}회) / 평균 식후혈당 ${avgPost}mg/dL (200 초과 ${over200}회) / 복약 ${medsCount}회"
                    val sleepData = "평균 수면시간 ${String.format("%.1f", avgSleep)}시간 / 평균 스트레스 ${stressLevelAvg}단계"
                    val nutritionData = "총 식사 ${meals.size}회 중 탄수화물 위주 ${carbs}회, 채소 포함 ${veggies}회"

                    // Instructions
                    val levelInst = "당신은 전문의입니다. 주어진 데이터를 보고 상태를 판정합니다. \"양호\", \"주의\", \"위험\" 중 하나만 출력하세요. 설명은 쓰지 마세요."
                    val endoPrioInst = "당신은 전문의입니다. 내분비 관리를 위해 가장 우선으로 개선할 항목을 고르세요. \"공복혈당\", \"식후혈당\", \"복약\" 중 하나만 출력하세요."
                    val sleepPrioInst = "당신은 전문의입니다. 수면/심리 관리를 위해 가장 우선으로 개선할 항목을 고르세요. \"수면시간\", \"수면규칙성\", \"스트레스\" 중 하나만 출력하세요."
                    val nutPrioInst = "당신은 전문의입니다. 영양 관리를 위해 가장 우선으로 개선할 항목을 고르세요. \"탄수화물\", \"채소섭취\", \"식사시간\" 중 하나만 출력하세요."
                    val urgentInst = "당신은 전문의입니다. 전체 데이터를 보고 가장 시급하게 관리해야 할 영역을 고르세요. \"내분비\", \"수면\", \"영양\" 중 하나만 출력하세요."
                    val toneInst = "당신은 주치의입니다. 환자에게 리포트를 전달할 때의 톤을 결정하세요. \"칭찬\", \"격려\", \"경고\" 중 하나만 출력하세요."

                    // 1/8
                    var modelEndoLevelStr = runClassification(levelInst, 
                        "[데이터]\n평균 공복혈당 95mg/dL (130 초과 0회) / 평균 식후혈당 128mg/dL (200 초과 0회) / 복약 14회 중 14회\n판정: 양호\n\n[데이터]\n평균 공복혈당 138mg/dL (130 초과 5회) / 평균 식후혈당 187mg/dL (200 초과 1회) / 복약 10회 중 8회\n판정: 주의\n\n[데이터]\n평균 공복혈당 205mg/dL (130 초과 12회) / 평균 식후혈당 271mg/dL (200 초과 9회) / 복약 12회 중 4회\n판정: 위험\n\n[데이터]\n$endocrineData\n판정:",
                        listOf("양호", "주의", "위험"), "내분비/판정", 1)
                    val modelEndoLevel = when(modelEndoLevelStr) { "양호"->HealthLevel.GOOD; "주의"->HealthLevel.WATCH; "위험"->HealthLevel.RISK; else->null }
                    val finalEndocrine = if (modelEndoLevel == null) { ruleEndocrine } else {
                        
                        if (modelEndoLevel == ruleEndocrine) {
                            modelEndoLevel
                        } else if (modelEndoLevel.ordinal > ruleEndocrine.ordinal) {
                            modelEndoLevel
                        } else {
                            ruleEndocrine
                        }
                    }
                    if (modelEndoLevelStr != null) {
                        if (modelEndoLevel == ruleEndocrine) levelMatchCount++; val reason = if (modelEndoLevel == ruleEndocrine) "일치" else if (modelEndoLevel != null && modelEndoLevel.ordinal > ruleEndocrine.ordinal) "모델 상향" else "규칙 우선"
                        debugAgentLogs.value += "  | 모델=$modelEndoLevelStr 규칙=$ruleEndocrine → $finalEndocrine ($reason)\n"
                    }

                    // 2/8
                    val endoPrio = runClassification(endoPrioInst, "[데이터]\n평균 공복혈당 180mg/dL (130 초과 5회) / 평균 식후혈당 128mg/dL (200 초과 0회) / 복약 14회 중 14회\n우선: 공복혈당\n\n[데이터]\n평균 공복혈당 95mg/dL (130 초과 0회) / 평균 식후혈당 250mg/dL (200 초과 8회) / 복약 14회 중 14회\n우선: 식후혈당\n\n[데이터]\n평균 공복혈당 140mg/dL (130 초과 2회) / 평균 식후혈당 180mg/dL (200 초과 1회) / 복약 14회 중 2회\n우선: 복약\n\n[데이터]\n$endocrineData\n우선:", listOf("공복혈당", "식후혈당", "복약"), "내분비/우선", 2) ?: "공복혈당"

                    // 3/8
                    var modelSleepLevelStr = runClassification(levelInst, "[데이터]\n평균 수면시간 7.5시간 / 평균 스트레스 1단계\n판정: 양호\n\n[데이터]\n평균 수면시간 6.0시간 / 평균 스트레스 3단계\n판정: 주의\n\n[데이터]\n평균 수면시간 4.5시간 / 평균 스트레스 5단계\n판정: 위험\n\n[데이터]\n$sleepData\n판정:", listOf("양호", "주의", "위험"), "수면/판정", 3)
                    val modelSleepLevel = when(modelSleepLevelStr) { "양호"->HealthLevel.GOOD; "주의"->HealthLevel.WATCH; "위험"->HealthLevel.RISK; else->null }
                    val finalSleep = if (modelSleepLevel == null) { ruleSleep } else {
                        
                        if (modelSleepLevel == ruleSleep) {
                            modelSleepLevel
                        } else if (modelSleepLevel.ordinal > ruleSleep.ordinal) {
                            modelSleepLevel
                        } else {
                            ruleSleep
                        }
                    }
                    if (modelSleepLevelStr != null) {
                        if (modelSleepLevel == ruleSleep) levelMatchCount++; val reason = if (modelSleepLevel == ruleSleep) "일치" else if (modelSleepLevel != null && modelSleepLevel.ordinal > ruleSleep.ordinal) "모델 상향" else "규칙 우선"
                        debugAgentLogs.value += "  | 모델=$modelSleepLevelStr 규칙=$ruleSleep → $finalSleep ($reason)\n"
                    }

                    // 4/8
                    val sleepPrio = runClassification(sleepPrioInst, "[데이터]\n평균 수면시간 4.0시간 / 평균 스트레스 1단계\n우선: 수면시간\n\n[데이터]\n평균 수면시간 7.0시간 / 평균 스트레스 5단계\n우선: 스트레스\n\n[데이터]\n평균 수면시간 6.5시간 / 평균 스트레스 2단계 (불규칙한 수면)\n우선: 수면규칙성\n\n[데이터]\n$sleepData\n우선:", listOf("수면시간", "수면규칙성", "스트레스"), "수면/우선", 4) ?: "수면시간"

                    // 5/8
                    var modelNutLevelStr = runClassification(levelInst, "[데이터]\n총 식사 10회 중 탄수화물 위주 3회, 채소 포함 7회\n판정: 양호\n\n[데이터]\n총 식사 10회 중 탄수화물 위주 6회, 채소 포함 2회\n판정: 주의\n\n[데이터]\n총 식사 10회 중 탄수화물 위주 9회, 채소 포함 0회\n판정: 위험\n\n[데이터]\n$nutritionData\n판정:", listOf("양호", "주의", "위험"), "영양/판정", 5)
                    val modelNutLevel = when(modelNutLevelStr) { "양호"->HealthLevel.GOOD; "주의"->HealthLevel.WATCH; "위험"->HealthLevel.RISK; else->null }
                    val finalNutrition = if (modelNutLevel == null) { ruleNutrition } else {
                        
                        if (modelNutLevel == ruleNutrition) {
                            modelNutLevel
                        } else if (modelNutLevel.ordinal > ruleNutrition.ordinal) {
                            modelNutLevel
                        } else {
                            ruleNutrition
                        }
                    }
                    if (modelNutLevelStr != null) {
                        if (modelNutLevel == ruleNutrition) levelMatchCount++; val reason = if (modelNutLevel == ruleNutrition) "일치" else if (modelNutLevel != null && modelNutLevel.ordinal > ruleNutrition.ordinal) "모델 상향" else "규칙 우선"
                        debugAgentLogs.value += "  | 모델=$modelNutLevelStr 규칙=$ruleNutrition → $finalNutrition ($reason)\n"
                    }

                    // 6/8
                    val nutPrio = runClassification(nutPrioInst, "[데이터]\n총 식사 10회 중 탄수화물 위주 9회, 채소 포함 4회\n우선: 탄수화물\n\n[데이터]\n총 식사 10회 중 탄수화물 위주 3회, 채소 포함 0회\n우선: 채소섭취\n\n[데이터]\n총 식사 10회 중 탄수화물 위주 5회, 채소 포함 3회 (야식 잦음)\n우선: 식사시간\n\n[데이터]\n$nutritionData\n우선:", listOf("탄수화물", "채소섭취", "식사시간"), "영양/우선", 6) ?: "탄수화물"

                    // 7/8
                    val urgentDomainStr = runClassification(urgentInst, "[상태]\n내분비 위험 / 수면 양호 / 영양 주의\n시급: 내분비\n\n[상태]\n내분비 주의 / 수면 위험 / 영양 주의\n시급: 수면\n\n[상태]\n내분비 주의 / 수면 양호 / 영양 위험\n시급: 영양\n\n[상태]\n내분비 ${finalEndocrine.label()} / 수면 ${finalSleep.label()} / 영양 ${finalNutrition.label()}\n시급:", listOf("내분비", "수면", "영양"), "시급영역", 7)
                    val urgentDomain = when(urgentDomainStr) { "수면"->ReportDomain.SLEEP_PSYCH; "영양"->ReportDomain.NUTRITION; else->ReportDomain.ENDOCRINE }
                    
                    // 8/8
                    val modelToneStr = runClassification(toneInst, "[상태]\n내분비 양호 / 수면 양호 / 영양 양호\n톤: 칭찬\n\n[상태]\n내분비 주의 / 수면 양호 / 영양 주의\n톤: 격려\n\n[상태]\n내분비 위험 / 수면 주의 / 영양 주의\n톤: 경고\n\n[상태]\n내분비 ${finalEndocrine.label()} / 수면 ${finalSleep.label()} / 영양 ${finalNutrition.label()}\n톤:", listOf("칭찬", "격려", "경고"), "전달톤", 8)
                    val modelTone = when(modelToneStr) { "칭찬"->ReportTone.PRAISE; "격려"->ReportTone.ENCOURAGE; "경고"->ReportTone.WARN; else->null }
                    val finalTone = when {
                        listOf(finalEndocrine, finalSleep, finalNutrition).any { it == HealthLevel.RISK } -> ReportTone.WARN
                        listOf(finalEndocrine, finalSleep, finalNutrition).all { it == HealthLevel.GOOD } -> modelTone ?: ReportTone.PRAISE
                        modelTone == ReportTone.PRAISE -> ReportTone.ENCOURAGE
                        else -> modelTone ?: ReportTone.ENCOURAGE
                    }
                    if (modelToneStr != null) debugAgentLogs.value += "  → 최종=$finalTone\n"
                    
                    var score = 100
                    when(finalEndocrine) { HealthLevel.RISK -> score -= 35; HealthLevel.WATCH -> score -= 15; else -> {} }
                    when(finalSleep) { HealthLevel.RISK -> score -= 25; HealthLevel.WATCH -> score -= 10; else -> {} }
                    when(finalNutrition) { HealthLevel.RISK -> score -= 20; HealthLevel.WATCH -> score -= 8; else -> {} }
                    score = score.coerceIn(0, 100)
                    
                    debugAgentLogs.value += "[점수 계산] 내분비=$finalEndocrine(-${if(finalEndocrine==HealthLevel.RISK) 35 else if (finalEndocrine==HealthLevel.WATCH) 15 else 0}) 수면=$finalSleep 영양=$finalNutrition → ${score}점\n"
                    debugAgentLogs.value += "[분류 성공률] $successfulParseCount / 8\n"
                    debugAgentLogs.value += "[판정 일치율] 모델과 규칙이 일치한 도메인 $levelMatchCount / 3\n"
                    
                    val totalElapsed = (System.currentTimeMillis() - generationStartTime) / 1000.0
                    debugAgentLogs.value += "[리포트 생성 완료] 총 ${String.format("%.1f", totalElapsed)}초 (호출 8회, 재시도 ${totalRetries}회)\n"

                    val endoFinding = AgentFinding(ReportDomain.ENDOCRINE, finalEndocrine, endoPrio, endocrineData)
                    val sleepFinding = AgentFinding(ReportDomain.SLEEP_PSYCH, finalSleep, sleepPrio, sleepData)
                    val nutFinding = AgentFinding(ReportDomain.NUTRITION, finalNutrition, nutPrio, nutritionData)
                    
                    val title = when(finalTone) {
                        ReportTone.PRAISE -> "완벽한 하루! 당코치가 응원해요"
                        ReportTone.ENCOURAGE -> "잘 하고 있어요, 조금만 더!"
                        ReportTone.WARN -> "지금 주의가 필요해요!"
                    }
                    
                    val summary = when (finalTone to urgentDomainStr) {
                        ReportTone.WARN to "내분비" -> "복약 이행률이 평소보다 낮고, 혈당이 불안정한 상태예요."
                        ReportTone.WARN to "수면" -> "수면 시간이 부족해 혈당 관리까지 흔들리고 있어요."
                        ReportTone.WARN to "영양" -> "탄수화물 위주 식사가 이어져 혈당이 오르기 쉬운 상태예요."
                        ReportTone.ENCOURAGE to "내분비" -> "혈당 관리가 조금 더 필요해요. 꾸준히 기록해 보세요."
                        ReportTone.ENCOURAGE to "수면" -> "조금만 더 푹 자면 활기찬 하루를 보낼 수 있어요."
                        ReportTone.ENCOURAGE to "영양" -> "채소를 조금 더 챙겨 먹으면 혈당 관리에 좋아요."
                        ReportTone.PRAISE to "내분비" -> "안정적인 혈당을 유지하고 있어요. 정말 훌륭해요!"
                        ReportTone.PRAISE to "수면" -> "충분한 수면과 휴식으로 건강을 잘 지키고 있어요."
                        ReportTone.PRAISE to "영양" -> "균형 잡힌 식단으로 훌륭하게 관리하고 있어요."
                        else -> "꾸준한 기록과 관리로 건강한 내일을 만들어가요."
                    }
                    
                    val isAiFallback = successfulParseCount < 4

                    // Tips
                    val tips = buildTips(urgentDomain, endoPrio, finalEndocrine, sleepPrio, finalSleep, nutPrio, finalNutrition)
                    
                    val payload = ReportPayload(
                        tone = finalTone,
                        urgentDomain = urgentDomain,
                        findings = listOf(endoFinding, sleepFinding, nutFinding),
                        metric1 = MetricTrend("공복 혈당", avgFasting.toString(), "mg/dL", fastingDirection, false),
                        metric2 = MetricTrend("복약 이행률", currentMedRate.toString(), "%", medDirection, true),
                        tips = tips
                    )
                    
                    val report = HealthReport(
                        title = title,
                        summary = summary,
                        score = score,
                        payload = payload,
                        findings = listOf(endoFinding, sleepFinding, nutFinding),
                        generatedAt = System.currentTimeMillis()
                    )
                    
                    val findingsJson = kotlinx.serialization.json.Json.encodeToString(
                        ReportPayload.serializer(),
                        payload
                    )

                    val insight = ReportInsight(
                        date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date()),
                        periodDays = days,
                        type = if (isAiFallback) "AI_FALLBACK" else "당코치 통합 분석",
                        title = title,
                        summary = summary,
                        description = "",
                        advice = "",
                        actionPlan = findingsJson,
                        score = score,
                        toneString = finalTone.name
                    )
                    reportRepo.insertInsight(insight)
                    _currentReport.value = report

                    return@withContext report

                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: IllegalStateException) {
                    debugAgentLogs.value += "\n[치명적] 즉시 실패 감지. 리포트 생성 중단\n${e.message}\n"
                    _generationProgress.value = ReportProgress.ERROR
                    return@withContext null
                } catch (e: Exception) {
                    Log.e(TAG, "Report generation failed", e)
                    debugAgentLogs.value += "리포트 생성 중 오류 발생: ${e.message}\n"
                    debugAgentLogs.value += e.stackTraceToString().lines().take(5).joinToString("\n") { "  $it" } + "\n"
                    _generationProgress.value = ReportProgress.ERROR
                    return@withContext null
                } finally {
                    if (_generationProgress.value != ReportProgress.ERROR) {
                        _generationProgress.value = ReportProgress.IDLE
                    }
                }
            }
        }
    }

    private fun buildTips(urgentDomain: ReportDomain, ep: String, el: HealthLevel, sp: String, sl: HealthLevel, np: String, nl: HealthLevel): List<ImprovementTip> {
        val tips = mutableListOf<ImprovementTip>()
        
        fun addTips(domain: ReportDomain, prio: String, lvl: HealthLevel) {
            if (lvl == HealthLevel.GOOD) {
                val tip = when(domain) {
                    ReportDomain.ENDOCRINE -> ImprovementTip("지금처럼 아침 혈당 기록을 이어가기", "꾸준한 기록이 최고의 관리입니다", TipTarget.GLUCOSE_RECORD, domain)
                    ReportDomain.SLEEP_PSYCH -> ImprovementTip("지금의 건강한 수면 패턴 유지하기", "충분한 수면은 혈당 안정에 큰 도움이 됩니다", TipTarget.LIFESTYLE_RECORD, domain)
                    ReportDomain.NUTRITION -> ImprovementTip("균형 잡힌 식단 꾸준히 유지하기", "좋은 영양 상태가 건강한 하루를 만듭니다", TipTarget.MEAL_RECORD, domain)
                }
                tips.add(tip)
                return
            }
            when (domain) {
                ReportDomain.ENDOCRINE -> when (prio) {
                    "복약" -> tips.add(ImprovementTip("아침 약 알림 설정하기", "복용 시간이 일정하면 공복혈당 변동이 줄어요", TipTarget.ALARM, domain))
                    "공복혈당" -> tips.add(ImprovementTip("기상 직후 혈당 재기", "같은 시각에 재면 변화 추이를 정확히 볼 수 있어요", TipTarget.GLUCOSE_RECORD, domain))
                    "식후혈당" -> tips.add(ImprovementTip("식후 30분 걷기", "가벼운 활동만으로 식후 혈당이 20~30 낮아질 수 있어요", null, domain))
                }
                ReportDomain.SLEEP_PSYCH -> when (prio) {
                    "수면시간" -> tips.add(ImprovementTip("취침 30분 전 스마트폰 끄기", "수면 호르몬 분비가 원활해져 깊은 잠을 잘 수 있어요", null, domain))
                    "수면규칙성" -> tips.add(ImprovementTip("매일 같은 시간에 일어나기", "생체 리듬이 안정되어 컨디션이 좋아집니다", TipTarget.LIFESTYLE_RECORD, domain))
                    "스트레스" -> tips.add(ImprovementTip("하루 5분 명상하기", "스트레스가 줄면 혈당 조절도 쉬워져요", null, domain))
                }
                ReportDomain.NUTRITION -> when (prio) {
                    "탄수화물" -> tips.add(ImprovementTip("식사 전 물 한 컵 마시기", "포만감을 주어 탄수화물 섭취량을 줄일 수 있어요", null, domain))
                    "채소섭취" -> tips.add(ImprovementTip("저녁 식사에 채소 반찬 하나 더", "식이섬유를 먼저 먹으면 혈당이 천천히 올라요", TipTarget.MEAL_RECORD, domain))
                    "식사시간" -> tips.add(ImprovementTip("야식 피하고 일찍 저녁 먹기", "공복 시간이 길어질수록 아침 혈당이 좋아집니다", TipTarget.MEAL_RECORD, domain))
                }
            }
        }
        
        addTips(urgentDomain, when(urgentDomain) { ReportDomain.ENDOCRINE->ep; ReportDomain.SLEEP_PSYCH->sp; ReportDomain.NUTRITION->np }, when(urgentDomain) { ReportDomain.ENDOCRINE->el; ReportDomain.SLEEP_PSYCH->sl; ReportDomain.NUTRITION->nl })
        
        ReportDomain.values().filter { it != urgentDomain }.forEach { domain ->
            addTips(domain, when(domain) { ReportDomain.ENDOCRINE->ep; ReportDomain.SLEEP_PSYCH->sp; ReportDomain.NUTRITION->np }, when(domain) { ReportDomain.ENDOCRINE->el; ReportDomain.SLEEP_PSYCH->sl; ReportDomain.NUTRITION->nl })
        }
        return tips.take(4)
    }

    fun resetProgress() {
        _generationProgress.value = ReportProgress.IDLE
        _generationStep.value = 0
    }
    
    suspend fun selfTest(): String = ""

    fun clearAgentLogs() {
        debugAgentLogs.value = ""
    }
}
