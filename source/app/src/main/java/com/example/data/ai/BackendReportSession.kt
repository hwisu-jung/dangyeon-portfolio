package com.example.data.ai

import android.content.Context
import com.example.data.clinical.GlucoseRangeAssessment
import com.example.data.clinical.assessType2GlucoseRange
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import com.example.data.local.entity.ReportInsight
import com.example.data.remote.BackendApiClient
import com.example.data.remote.BackendReportMetrics
import com.example.data.remote.BackendReportRequest
import com.example.data.remote.BackendHealthReport
import com.example.data.repository.ReportRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class BackendReportSession(
    private val generateRemoteReport: suspend (BackendReportRequest) -> BackendHealthReport = BackendApiClient::generateReport,
    private val isBackendConfigured: () -> Boolean = BackendApiClient::isConfigured
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _generationProgress = MutableStateFlow(ReportProgress.IDLE)
    val generationProgress: StateFlow<ReportProgress> = _generationProgress.asStateFlow()
    private val _generationStep = MutableStateFlow(0)
    val generationStep: StateFlow<Int> = _generationStep.asStateFlow()
    private val _currentReport = MutableStateFlow<HealthReport?>(null)
    val currentReport: StateFlow<HealthReport?> = _currentReport.asStateFlow()
    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()
    private val _agentCalls = MutableStateFlow(initialAgentCalls())
    val agentCalls: StateFlow<List<ReportAgentCallState>> = _agentCalls.asStateFlow()
    val debugAgentLogs = MutableStateFlow("")

    suspend fun generateReport(
        @Suppress("UNUSED_PARAMETER") context: Context,
        medicationLogs: List<MedicationLog>,
        glucoseRecords: List<GlucoseRecord>,
        lifestyleRecords: List<LifestyleRecord>,
        reportRepo: ReportRepository,
        days: Int = 7,
        persistInsight: Boolean = true
    ): HealthReport? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                require(glucoseRecords.isNotEmpty()) {
                    "리포트를 만들려면 혈당 기록이 1건 이상 필요합니다."
                }
                check(isBackendConfigured()) {
                    BackendApiClient.configurationMessage()
                }
                _lastError.value = ""
                _generationProgress.value = ReportProgress.CLASSIFICATION
                _generationStep.value = 1
                _agentCalls.value = initialAgentCalls()
                debugAgentLogs.value = "--- 서버 기반 AI 리포트 시작 ---\n"

                val score = calculateScore(glucoseRecords, medicationLogs, lifestyleRecords)
                val metrics = aggregateMetrics(glucoseRecords, medicationLogs, lifestyleRecords)
                _generationProgress.value = ReportProgress.CLASSIFICATION
                _generationStep.value = 2
                _agentCalls.value = _agentCalls.value.map {
                    it.copy(status = ReportAgentCallStatus.CALLING)
                }

                val backend = generateRemoteReport(
                    BackendReportRequest(
                        periodDays = days,
                        healthScore = score.total,
                        metrics = metrics
                    )
                )
                _agentCalls.value = _agentCalls.value.map {
                    it.copy(status = ReportAgentCallStatus.SUCCEEDED)
                }
                _generationProgress.value = ReportProgress.CLASSIFICATION
                _generationStep.value = 3

                val report = backend.toHealthReport(score, metrics)
                if (persistInsight) {
                    val now = System.currentTimeMillis()
                    reportRepo.insertInsight(
                        ReportInsight(
                            date = java.text.SimpleDateFormat(
                                "yyyy-MM-dd",
                                java.util.Locale.getDefault()
                            ).format(java.util.Date(now)),
                            periodDays = days,
                            type = "서버 AI 건강 리포트",
                            title = report.title.orEmpty(),
                            summary = report.summary.orEmpty(),
                            description = "",
                            advice = report.payload.coordinatorAdvice,
                            actionPlan = json.encodeToString(ReportPayload.serializer(), report.payload),
                            score = report.score,
                            toneString = report.payload.tone.name,
                            timestamp = now
                        )
                    )
                }
                _currentReport.value = report
                debugAgentLogs.value += "--- 서버 리포트 생성 완료 ---\n"
                report
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _lastError.value = error.message ?: "리포트 생성 중 오류가 발생했습니다."
                debugAgentLogs.value += "[오류] ${_lastError.value}\n"
                _generationProgress.value = ReportProgress.ERROR
                null
            } finally {
                if (_generationProgress.value != ReportProgress.ERROR) {
                    _generationProgress.value = ReportProgress.IDLE
                }
            }
        }
    }

    fun resetProgress() {
        _generationProgress.value = ReportProgress.IDLE
        _generationStep.value = 0
        _lastError.value = ""
    }

    suspend fun selfTest(): String = if (BackendApiClient.isConfigured()) {
        "AI 백엔드 주소가 설정되어 있습니다."
    } else {
        BackendApiClient.configurationMessage()
    }

    fun clearAgentLogs() {
        debugAgentLogs.value = ""
    }

    private fun calculateScore(
        glucoseRecords: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>
    ): HealthScoreComputation {
        val supported = glucoseRecords.mapNotNull { record ->
            val assessment = assessType2GlucoseRange(
                record.glucoseValue,
                record.measurementType
            )
            assessment.takeUnless { it == GlucoseRangeAssessment.UNSPECIFIED }
                ?.let { record to it }
        }
        require(supported.isNotEmpty()) {
            "공복·식전·식후 2시간 중 하나로 저장된 혈당 기록이 필요합니다."
        }
        val nutritionRecordCount = lifestyleRecords.count {
            it.mealContent.isNotBlank() || it.nutritionInfo.isNotBlank()
        } + glucoseRecords.count {
            it.mealMemo.isNotBlank() || it.mealType.isNotBlank()
        }
        return ReportScoreCalculator.calculate(
            ReportScoreInputs(
                glucoseRecordCount = supported.size,
                withinTargetCount = supported.count { (_, assessment) ->
                    assessment == GlucoseRangeAssessment.RECOMMENDED ||
                        assessment == GlucoseRangeAssessment.ACCEPTABLE
                },
                hypoglycemiaCount = supported.count { (record, _) -> record.glucoseValue < 70 },
                medicationRecordCount = medicationLogs.size,
                medicationTakenCount = medicationLogs.count { it.taken },
                sleepHours = lifestyleRecords.mapNotNull { it.sleepHours },
                stressLevels = lifestyleRecords.mapNotNull { it.stressLevel },
                nutritionRecordCount = nutritionRecordCount
            )
        )
    }

    private fun aggregateMetrics(
        glucoseRecords: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>
    ): BackendReportMetrics {
        val fasting = glucoseRecords.filter {
            it.measurementType.trim() == "공복" || it.measurementType.trim() == "식전"
        }
        val postMeal = glucoseRecords.filter {
            it.measurementType.contains("식후 2시간")
        }
        return BackendReportMetrics(
            averageFastingGlucose = fasting.averageGlucose(),
            averagePostMealGlucose = postMeal.averageGlucose(),
            medicationAdherence = medicationLogs.takeIf { it.isNotEmpty() }?.let { logs ->
                logs.count { it.taken } * 100.0 / logs.size
            }?.roundToTwoDecimals(),
            averageSleepHours = lifestyleRecords.mapNotNull { it.sleepHours }
                .averageOrNull()?.roundToTwoDecimals(),
            averageExerciseMinutes = lifestyleRecords.mapNotNull { it.exerciseMinutes }
                .averageOrNull()?.roundToTwoDecimals(),
            averageWaterCups = lifestyleRecords.mapNotNull { it.waterCups }
                .averageOrNull()?.roundToTwoDecimals()
        )
    }

    private fun com.example.data.remote.BackendHealthReport.toHealthReport(
        score: HealthScoreComputation,
        metrics: BackendReportMetrics
    ): HealthReport {
        val toneValue = runCatching { ReportTone.valueOf(tone) }
            .getOrDefault(ReportTone.ENCOURAGE)
        val domains = listOf(
            ReportDomain.ENDOCRINE,
            ReportDomain.NUTRITION,
            ReportDomain.SLEEP_PSYCH
        )
        val tips = advice.take(3).mapIndexed { index, text ->
            val domain = domains[index % domains.size]
            ImprovementTip(
                action = text.take(15),
                reason = text,
                deepLink = null,
                domain = domain
            )
        }
        val findings = domains.map { domain ->
            AgentFinding(
                domain = domain,
                level = score.levelFor(domain),
                priorityItem = if (domain == score.urgentDomain) "우선 확인" else null
            )
        }
        return HealthReport(
            title = title,
            summary = summary,
            score = healthScore,
            payload = ReportPayload(
                tone = toneValue,
                urgentDomain = score.urgentDomain,
                findings = findings,
                metric1 = metrics.averageFastingGlucose?.let {
                    MetricTrend("평균 공복혈당", it.formatMetric(), "mg/dL", null, false)
                },
                metric2 = metrics.averagePostMealGlucose?.let {
                    MetricTrend("평균 식후혈당", it.formatMetric(), "mg/dL", null, false)
                },
                tips = tips,
                scoreBreakdown = score.breakdown,
                provider = "YakSok AI Backend",
                interpretation = summary,
                coordinatorAdvice = advice.joinToString("\n"),
                disclaimer = disclaimer
            ),
            findings = findings
        )
    }

    private fun initialAgentCalls(): List<ReportAgentCallState> =
        ReportAgentRole.entries.mapIndexed { index, role ->
            ReportAgentCallState(role = role, callNumber = index + 1)
        }
}

private fun List<GlucoseRecord>.averageGlucose(): Double? =
    takeIf { it.isNotEmpty() }
        ?.map { it.glucoseValue }
        ?.average()
        ?.roundToTwoDecimals()

private fun <T : Number> List<T>.averageOrNull(): Double? =
    takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average()

private fun Double.roundToTwoDecimals(): Double =
    (this * 100.0).roundToInt() / 100.0

private fun Double.formatMetric(): String =
    if (this % 1.0 == 0.0) toInt().toString() else toString()
