package com.example.ui.screens.report

import com.example.data.ai.HealthLevel
import com.example.data.ai.HealthReport
import com.example.data.ai.ClaimCertainty
import com.example.data.ai.ReportDomain
import com.example.data.ai.onePerSpecialist
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** 기존 기록 기반 근거 리포트가 화면과 생성 구현 사이에서 사용하는 계약. */
enum class GroundedReportPhase {
    IDLE,
    LOOKING_UP_REFERENCES,
    GENERATING_REPORT,
    VERIFYING_NUMBERS,
    SUCCESS,
    ERROR
}

@Serializable
enum class EvidenceSourceType {
    GUIDELINE,
    USER_RECORDS
}

@Serializable
enum class EvidenceStatus {
    ATTENTION,
    REVIEW,
    GOOD,
    NEUTRAL
}

data class GroundedReportInput(
    val periodDays: Int,
    val glucoseRecords: List<GlucoseRecord>,
    val medicationLogs: List<MedicationLog>,
    val lifestyleRecords: List<LifestyleRecord>
)

@Serializable
data class GroundedEvidenceUiModel(
    val title: String,
    val valueText: String,
    val statusLabel: String,
    val status: EvidenceStatus,
    val interpretation: String,
    val sourceType: EvidenceSourceType,
    val sourceDocument: String,
    val sourcePage: String? = null,
    val sourceSection: String? = null,
    val verifiedNumbers: List<String> = emptyList()
)

@Serializable
data class GroundedActionUiModel(
    val timeframe: String,
    val title: String,
    val description: String,
    val reason: String,
    val isPriority: Boolean = false
)

@Serializable
data class GroundedDataQualityUiModel(
    val score: Int,
    val sufficient: Boolean,
    val glucoseCount: Int,
    val medicationCount: Int,
    val sleepCount: Int,
    val stressCount: Int,
    val missingItems: List<String> = emptyList(),
    val followUpQuestions: List<String> = emptyList()
)

@Serializable
data class GroundedClaimUiModel(
    val claimId: String,
    val domainLabel: String,
    val statement: String,
    val certaintyLabel: String,
    val recordCount: Int,
    val evidenceLabels: List<String> = emptyList(),
    val missingData: List<String> = emptyList(),
    val isConsensus: Boolean = false
)

@Serializable
data class GroundedConflictUiModel(
    val topic: String,
    val claimIds: List<String>,
    val resolution: String
)

@Serializable
data class GroundedReportUiModel(
    val periodDays: Int,
    val headline: String,
    val summary: String,
    val totalRecordCount: Int,
    val evidence: List<GroundedEvidenceUiModel>,
    val actions: List<GroundedActionUiModel>,
    val doctorQuestions: List<String>,
    val doctorBriefText: String,
    val missingRecordTypes: List<String>,
    val checkedNumbers: List<String>,
    val blockedNumbers: List<String> = emptyList(),
    val isDemo: Boolean = true,
    val generatedAt: Long = System.currentTimeMillis(),
    val dataQuality: GroundedDataQualityUiModel? = null,
    val claims: List<GroundedClaimUiModel> = emptyList(),
    val conflicts: List<GroundedConflictUiModel> = emptyList(),
    val blockedGroundingLinks: List<String> = emptyList()
)

/** Gemini 검증 파이프라인 결과를 책형 리포트 화면 계약으로 변환한다. */
object GroundedReportMapper {
    fun fromHealthReport(
        report: HealthReport,
        input: GroundedReportInput
    ): GroundedReportUiModel {
        val payload = report.payload
        val endocrineFinding = payload.findings.firstOrNull { it.domain == ReportDomain.ENDOCRINE }
        val evidence = buildList {
            payload.metric1?.let { metric ->
                add(metricEvidence(metric, payload.evidence.firstOrNull { it.key.contains("fasting") }, endocrineFinding?.level))
            }
            payload.metric2?.let { metric ->
                add(metricEvidence(metric, payload.evidence.firstOrNull { it.key.contains("postprandial") }, endocrineFinding?.level))
            }
            addMedicationEvidence(input.medicationLogs)?.let(::add)
            addSleepEvidence(input.lifestyleRecords)?.let(::add)
            addStressEvidence(input.lifestyleRecords)?.let(::add)
        }
        val actions = payload.tips.onePerSpecialist().mapIndexed { index, tip ->
            GroundedActionUiModel(
                timeframe = if (index == 0) "이번 주 우선" else "이번 주",
                title = tip.action,
                description = tip.reason,
                reason = when (tip.domain) {
                    ReportDomain.ENDOCRINE -> "혈당·복약 기록과 진료지침 근거를 함께 분석한 제안입니다."
                    ReportDomain.NUTRITION -> "혈당과 식사·생활 기록을 함께 분석한 제안입니다."
                    ReportDomain.SLEEP_PSYCH -> "수면·스트레스 기록을 함께 분석한 제안입니다."
                },
                isPriority = index == 0 || tip.domain == payload.urgentDomain
            )
        }.ifEmpty {
            listOf(
                GroundedActionUiModel(
                    timeframe = "이번 주",
                    title = "같은 조건으로 건강 기록을 이어가세요",
                    description = payload.coordinatorAdvice.ifBlank { "기록 조건을 일정하게 유지하면 다음 리포트에서 변화를 더 정확히 비교할 수 있습니다." },
                    reason = "현재 기록에서 확인 가능한 흐름을 다음 분석과 비교하기 위한 행동입니다."
                )
            )
        }
        val questions = buildDoctorQuestions(report)
        val totalRecords = input.glucoseRecords.size + input.medicationLogs.size + input.lifestyleRecords.size
        val missingRecordTypes = buildList {
            if (input.glucoseRecords.isEmpty()) add("혈당")
            if (input.medicationLogs.isEmpty()) add("복약")
            if (input.lifestyleRecords.none { it.sleepHours != null }) add("수면")
            if (input.lifestyleRecords.none { it.stressLevel != null }) add("스트레스")
        }
        val checkedNumbers = buildList {
            listOfNotNull(payload.metric1?.value, payload.metric2?.value).forEach(::add)
            payload.evidence.forEach { source ->
                Regex("\\d+(?:\\.\\d+)?").findAll(source.referenceValue).forEach { add(it.value) }
            }
        }.distinct()
        val evidenceLabelsById = payload.evidence.associate { it.key to it.label }
        val consensusIds = payload.synthesis.consensusClaimIds.toSet()
        val claims = payload.claims.map { claim ->
            GroundedClaimUiModel(
                claimId = claim.claimId,
                domainLabel = when (claim.domain) {
                    ReportDomain.ENDOCRINE -> "내분비"
                    ReportDomain.NUTRITION -> "영양"
                    ReportDomain.SLEEP_PSYCH -> "심리·수면"
                },
                statement = claim.statement,
                certaintyLabel = when (claim.certainty) {
                    ClaimCertainty.CONFIRMED -> "근거 확인"
                    ClaimCertainty.LIMITED -> "제한적 해석"
                    ClaimCertainty.INSUFFICIENT -> "자료 부족"
                },
                recordCount = claim.recordIds.size,
                evidenceLabels = claim.evidenceIds.map { evidenceLabelsById[it] ?: it },
                missingData = claim.missingData,
                isConsensus = claim.claimId in consensusIds
            )
        }
        val quality = payload.dataQuality?.let {
            GroundedDataQualityUiModel(
                score = it.score,
                sufficient = it.sufficient,
                glucoseCount = it.glucoseRecordCount,
                medicationCount = it.medicationRecordCount,
                sleepCount = it.sleepRecordCount,
                stressCount = it.stressRecordCount,
                missingItems = it.missingItems,
                followUpQuestions = it.followUpQuestions
            )
        }

        return GroundedReportUiModel(
            periodDays = input.periodDays,
            headline = report.title.orEmpty().ifBlank { "건강 기록 분석이 완료됐습니다" },
            summary = report.summary.orEmpty().ifBlank { payload.interpretation },
            totalRecordCount = totalRecords,
            evidence = evidence,
            actions = actions,
            doctorQuestions = questions,
            doctorBriefText = buildDoctorBrief(report, input.periodDays, evidence, questions),
            missingRecordTypes = missingRecordTypes,
            checkedNumbers = checkedNumbers,
            blockedNumbers = payload.validation?.blockedNumbers.orEmpty(),
            isDemo = false,
            generatedAt = report.generatedAt,
            dataQuality = quality,
            claims = claims,
            conflicts = payload.synthesis.conflicts.map {
                GroundedConflictUiModel(it.topic, it.claimIds, it.resolution)
            },
            blockedGroundingLinks = buildList {
                addAll(payload.validation?.blockedClaimIds.orEmpty())
                addAll(payload.validation?.blockedRecordIds.orEmpty())
                addAll(payload.validation?.blockedEvidenceIds.orEmpty())
            }.distinct()
        )
    }

    private fun metricEvidence(
        metric: com.example.data.ai.MetricTrend,
        source: com.example.data.ai.ReportEvidence?,
        level: HealthLevel?
    ): GroundedEvidenceUiModel {
        val status = when (level) {
            HealthLevel.RISK -> EvidenceStatus.ATTENTION
            HealthLevel.WATCH -> EvidenceStatus.REVIEW
            HealthLevel.GOOD -> EvidenceStatus.GOOD
            else -> EvidenceStatus.NEUTRAL
        }
        val statusLabel = when (status) {
            EvidenceStatus.ATTENTION -> "우선 확인"
            EvidenceStatus.REVIEW -> "관찰 필요"
            EvidenceStatus.GOOD -> "목표 범위"
            EvidenceStatus.NEUTRAL -> "근거 대조"
        }
        return GroundedEvidenceUiModel(
            title = metric.label,
            valueText = "${metric.value} ${metric.unit}",
            statusLabel = statusLabel,
            status = status,
            interpretation = source?.let {
                "사용자 기록의 평균을 ${it.label} ${it.referenceValue} ${it.unit} 근거와 함께 확인했습니다. 개인별 목표는 담당 의료진과 상의해야 합니다."
            } ?: "사용자가 입력한 동일 측정 유형의 기록에서 계산한 평균입니다.",
            sourceType = if (source != null) EvidenceSourceType.GUIDELINE else EvidenceSourceType.USER_RECORDS,
            sourceDocument = source?.sourceTitle ?: "앱에 저장된 혈당 기록",
            sourcePage = source?.let { (it.printedPage ?: it.sourcePage).toString() },
            sourceSection = source?.label,
            verifiedNumbers = listOf(metric.value) + (source?.let {
                Regex("\\d+(?:\\.\\d+)?").findAll(it.referenceValue).map { match -> match.value }.toList()
            } ?: emptyList())
        )
    }

    private fun addMedicationEvidence(logs: List<MedicationLog>): GroundedEvidenceUiModel? {
        if (logs.isEmpty()) return null
        val taken = logs.count { it.taken }
        val adherence = (taken * 100.0 / logs.size).roundToInt()
        return GroundedEvidenceUiModel(
            title = "복약 이행률",
            valueText = "$adherence%",
            statusLabel = "기록 요약",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "예정된 복약 기록 중 복용 완료로 입력한 비율입니다. 임의의 의학적 목표 수치는 적용하지 않았습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 복약 기록 ${logs.size}건",
            verifiedNumbers = listOf(adherence.toString(), taken.toString(), logs.size.toString())
        )
    }

    private fun addSleepEvidence(records: List<LifestyleRecord>): GroundedEvidenceUiModel? {
        val values = records.mapNotNull { it.sleepHours }
        if (values.isEmpty()) return null
        val average = String.format(java.util.Locale.US, "%.1f", values.average())
        return GroundedEvidenceUiModel(
            title = "평균 수면시간",
            valueText = "$average 시간",
            statusLabel = "기록 경향",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "사용자가 입력한 수면시간 평균이며 의학적 위험 판정에는 사용하지 않았습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 수면 기록 ${values.size}건",
            verifiedNumbers = listOf(average, values.size.toString())
        )
    }

    private fun addStressEvidence(records: List<LifestyleRecord>): GroundedEvidenceUiModel? {
        val values = records.mapNotNull { it.stressLevel }
        if (values.isEmpty()) return null
        val average = String.format(java.util.Locale.US, "%.1f", values.average())
        return GroundedEvidenceUiModel(
            title = "평균 스트레스 기록",
            valueText = "$average / 5",
            statusLabel = "기록 경향",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "사용자가 기록한 주관적 스트레스 점수의 평균이며 진단에는 사용하지 않았습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 스트레스 기록 ${values.size}건",
            verifiedNumbers = listOf(average, "5", values.size.toString())
        )
    }

    private fun buildDoctorQuestions(report: HealthReport): List<String> = buildList {
        report.payload.metric1?.let { add("제 평균 공복혈당 ${it.value} ${it.unit} 기록을 기준으로 재검사 시점과 개인 목표를 어떻게 정하면 좋을까요?") }
        report.payload.metric2?.let { add("제 평균 식후 2시간 혈당 ${it.value} ${it.unit} 기록에서 추가로 확인할 점이 있나요?") }
        add("현재 기록에서 추가로 남겨야 할 검사 결과나 생활 기록이 있나요?")
    }.take(3)

    private fun buildDoctorBrief(
        report: HealthReport,
        periodDays: Int,
        evidence: List<GroundedEvidenceUiModel>,
        questions: List<String>
    ): String = buildString {
        appendLine("[당연 ${periodDays}일 건강 기록 요약]")
        appendLine(report.title.orEmpty())
        evidence.forEach { appendLine("- ${it.title}: ${it.valueText} (${it.statusLabel})") }
        appendLine()
        appendLine("[의료진에게 확인할 질문]")
        questions.forEachIndexed { index, question -> appendLine("${index + 1}. $question") }
        append("※ 사용자 기록과 명시된 참고 자료 기반이며 의료적 진단을 대신하지 않습니다.")
    }
}

interface GroundedReportPipeline {
    suspend fun generate(
        input: GroundedReportInput,
        onPhaseChanged: suspend (GroundedReportPhase) -> Unit
    ): GroundedReportUiModel
}

/**
 * 1주차 화면 연결용 결정적 구현.
 * 실제 연동에서는 이 구현만 참고치 조회 → Gemini → 숫자 검증 파이프라인으로 교체한다.
 */
class FakeGroundedReportPipeline(
    private val stageDelayMillis: Long = 850L
) : GroundedReportPipeline {
    override suspend fun generate(
        input: GroundedReportInput,
        onPhaseChanged: suspend (GroundedReportPhase) -> Unit
    ): GroundedReportUiModel {
        onPhaseChanged(GroundedReportPhase.LOOKING_UP_REFERENCES)
        delay(stageDelayMillis)
        onPhaseChanged(GroundedReportPhase.GENERATING_REPORT)
        delay(stageDelayMillis)
        onPhaseChanged(GroundedReportPhase.VERIFYING_NUMBERS)
        delay(stageDelayMillis)

        val evidence = buildList {
            addGlucoseEvidence(input.glucoseRecords)?.let(::add)
            addMedicationEvidence(input.medicationLogs)?.let(::add)
            addSleepEvidence(input.lifestyleRecords)?.let(::add)
            addStressEvidence(input.lifestyleRecords)?.let(::add)
        }
        val totalRecords = input.glucoseRecords.size + input.medicationLogs.size + input.lifestyleRecords.size

        val attentionCount = evidence.count { it.status == EvidenceStatus.ATTENTION }
        val reviewCount = evidence.count { it.status == EvidenceStatus.REVIEW }
        val headline = when {
            attentionCount > 0 -> "우선 확인이 필요한 지표가 ${attentionCount}개 있습니다"
            reviewCount > 0 -> "지속해서 살펴볼 지표가 ${reviewCount}개 있습니다"
            evidence.isNotEmpty() -> "기록된 건강 지표를 안정적으로 분석했습니다"
            else -> "분석할 수 있는 수치 기록이 부족합니다"
        }

        val actions = buildActions(input)
        val doctorQuestions = buildDoctorQuestions(input)
        val missingRecordTypes = buildList {
            if (input.glucoseRecords.isEmpty()) add("혈당")
            if (input.medicationLogs.isEmpty()) add("복약")
            if (input.lifestyleRecords.none { it.sleepHours != null }) add("수면")
            if (input.lifestyleRecords.none { it.stressLevel != null }) add("스트레스")
        }

        return GroundedReportUiModel(
            periodDays = input.periodDays,
            headline = headline,
            summary = if (evidence.isEmpty()) {
                "분석할 수 있는 수치 기록이 아직 부족합니다."
            } else {
                "최근 ${input.periodDays}일 동안 저장된 기록 ${totalRecords}건을 항목별로 집계했습니다. " +
                    "진료지침 근거와 사용자 기록에서 계산한 수치를 구분해 표시합니다."
            },
            totalRecordCount = totalRecords,
            evidence = evidence,
            actions = actions,
            doctorQuestions = doctorQuestions,
            doctorBriefText = buildDoctorBrief(input, evidence, doctorQuestions),
            missingRecordTypes = missingRecordTypes,
            checkedNumbers = evidence.flatMap { it.verifiedNumbers }.distinct()
        )
    }

    private fun buildActions(input: GroundedReportInput): List<GroundedActionUiModel> {
        val actions = mutableListOf<GroundedActionUiModel>()
        val fasting = input.glucoseRecords.filter { it.measurementType.contains("공복") }
        if (fasting.isNotEmpty()) {
            val average = fasting.map { it.glucoseValue }.average().roundToInt()
            when {
                average >= 126 -> actions += GroundedActionUiModel(
                    timeframe = "다음 3회 측정",
                    title = "같은 조건의 공복혈당 기록을 더 확보하세요",
                    description = "금식 시간과 측정 시각을 확인하고 같은 조건으로 기록해 일시적인 수치인지 반복되는 흐름인지 구분하세요.",
                    reason = "현재 공복혈당 기록 평균 $average mg/dL를 재확인하기 위해 필요해요.",
                    isPriority = true
                )
                average >= 100 -> actions += GroundedActionUiModel(
                    timeframe = "이번 주",
                    title = "공복혈당과 전날 생활 기록을 함께 남기세요",
                    description = "혈당 기록에 전날 식사·운동·수면 메모를 함께 남기면 다음 리포트에서 변화 원인을 비교하기 쉬워집니다.",
                    reason = "공복혈당 기록 평균 $average mg/dL의 반복 여부를 확인하기 위해 필요해요.",
                    isPriority = true
                )
                else -> actions += GroundedActionUiModel(
                    timeframe = "이번 주",
                    title = "현재 측정 조건을 유지해 기록하세요",
                    description = "비슷한 시간과 조건에서 기록하면 다음 리포트의 비교 신뢰도가 높아집니다.",
                    reason = "공복혈당 기록의 일관된 추세를 만들기 위한 행동이에요."
                )
            }
        } else if (input.glucoseRecords.isNotEmpty()) {
            actions += GroundedActionUiModel(
                timeframe = "다음 기록부터",
                title = "혈당 측정 유형을 빠짐없이 선택하세요",
                description = "공복·식전·식후를 구분해야 각 측정값에 맞는 진료지침 참고치를 정확히 연결할 수 있습니다.",
                reason = "현재 혈당 기록은 측정 조건이 섞여 있어 의학적 기준 비교를 보류했어요.",
                isPriority = true
            )
        }

        if (input.medicationLogs.isNotEmpty()) {
            val taken = input.medicationLogs.count { it.taken }
            val adherence = (taken * 100.0 / input.medicationLogs.size).roundToInt()
            if (adherence < 100) {
                actions += GroundedActionUiModel(
                    timeframe = "오늘",
                    title = "복약 누락 기록의 이유를 확인하세요",
                    description = "알림 시간, 외출, 약 부족 등 누락 원인을 메모하면 반복되는 상황을 찾아 알림 계획을 조정할 수 있습니다.",
                    reason = "최근 복약 완료 기록은 ${input.medicationLogs.size}회 중 ${taken}회예요.",
                    isPriority = adherence < 50
                )
            }
        }

        val sleepCount = input.lifestyleRecords.count { it.sleepHours != null }
        val stressCount = input.lifestyleRecords.count { it.stressLevel != null }
        if (sleepCount < 3 || stressCount < 3) {
            val missing = buildList {
                if (sleepCount < 3) add("수면")
                if (stressCount < 3) add("스트레스")
            }
            actions += GroundedActionUiModel(
                timeframe = "다음 3일",
                title = "${missing.joinToString("·")} 기록을 보강하세요",
                description = "연속 기록이 쌓이면 혈당·복약 기록과 같은 날짜의 생활 패턴을 비교할 수 있습니다.",
                reason = "현재 선택 기간에는 비교 가능한 연속 기록이 부족해요."
            )
        }

        return actions.take(3)
    }

    private fun buildDoctorQuestions(input: GroundedReportInput): List<String> {
        val questions = mutableListOf<String>()
        val fasting = input.glucoseRecords.filter { it.measurementType.contains("공복") }
        if (fasting.isNotEmpty()) {
            val average = fasting.map { it.glucoseValue }.average().roundToInt()
            if (average >= 126) {
                questions += "자가측정 공복혈당 평균이 $average mg/dL인데, 의료기관에서 어떤 확인 검사가 필요한가요?"
            } else if (average >= 100) {
                questions += "공복혈당 기록 평균이 $average mg/dL인데, 재검사 시점과 관리 목표를 어떻게 잡아야 하나요?"
            }
        }
        if (input.medicationLogs.isNotEmpty() && input.medicationLogs.any { !it.taken }) {
            questions += "복약을 놓치는 상황이 반복될 때 복용 시간이나 알림 계획을 어떻게 조정하면 좋을까요?"
        }
        questions += "제 기록에서 추가로 확인해야 할 검사나 생활 기록이 있나요?"
        return questions.take(3)
    }

    private fun buildDoctorBrief(
        input: GroundedReportInput,
        evidence: List<GroundedEvidenceUiModel>,
        questions: List<String>
    ): String = buildString {
        appendLine("[당연 ${input.periodDays}일 건강 기록 요약]")
        evidence.forEach { appendLine("- ${it.title}: ${it.valueText} (${it.statusLabel})") }
        appendLine()
        appendLine("[의료진에게 확인할 질문]")
        questions.forEachIndexed { index, question -> appendLine("${index + 1}. $question") }
        append("※ 사용자 입력 기록 기반 요약이며 의료적 진단을 대신하지 않습니다.")
    }

    private fun addGlucoseEvidence(records: List<GlucoseRecord>): GroundedEvidenceUiModel? {
        if (records.isEmpty()) return null
        val fastingRecords = records.filter { it.measurementType.contains("공복") }
        if (fastingRecords.isNotEmpty()) {
            val average = fastingRecords.map { it.glucoseValue }.average().roundToInt()
            val assessment = when {
                average < 100 -> Triple("참고치 내", EvidenceStatus.GOOD, "진료지침의 공복혈당 100 mg/dL 미만 기준과 함께 확인할 수 있습니다.")
                average < 126 -> Triple("경계 구간", EvidenceStatus.REVIEW, "진료지침의 공복혈당 100~125 mg/dL 구간과 함께 확인할 수 있습니다.")
                else -> Triple("확인 필요", EvidenceStatus.ATTENTION, "진료지침의 공복혈당 126 mg/dL 이상 기준과 함께 확인할 수 있습니다.")
            }
            return GroundedEvidenceUiModel(
                title = "공복혈당 기록 평균",
                valueText = "$average mg/dL",
                statusLabel = assessment.first,
                status = assessment.second,
                interpretation = "${assessment.third} 자가측정 기록의 평균은 의료기관의 진단 결과를 대신하지 않습니다.",
                sourceType = EvidenceSourceType.GUIDELINE,
                sourceDocument = "2025 당뇨병 진료지침 제9판",
                sourcePage = null,
                sourceSection = "당뇨병 진단 기준",
                verifiedNumbers = listOf(average.toString(), "100", "126")
            )
        }

        val average = records.map { it.glucoseValue }.average().roundToInt()
        return GroundedEvidenceUiModel(
            title = "전체 혈당 기록 평균",
            valueText = "$average mg/dL",
            statusLabel = "판정 보류",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "측정 시점이 서로 다른 혈당 기록의 단순 평균입니다. 측정 유형별 기준이 연결되기 전에는 의학적 판정을 표시하지 않습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 혈당 기록 ${records.size}건",
            verifiedNumbers = listOf(average.toString(), records.size.toString())
        )
    }

    private fun addMedicationEvidence(logs: List<MedicationLog>): GroundedEvidenceUiModel? {
        if (logs.isEmpty()) return null
        val takenCount = logs.count { it.taken }
        val adherence = (takenCount * 100.0 / logs.size).roundToInt()
        return GroundedEvidenceUiModel(
            title = "복약 이행률",
            valueText = "$adherence%",
            statusLabel = "기록 요약",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "예정된 복약 기록 중 복용 완료로 기록한 비율입니다. 임의의 의학적 목표 수치는 적용하지 않았습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 복약 기록 ${logs.size}건",
            verifiedNumbers = listOf(adherence.toString(), takenCount.toString(), logs.size.toString())
        )
    }

    private fun addSleepEvidence(records: List<LifestyleRecord>): GroundedEvidenceUiModel? {
        val sleepValues = records.mapNotNull { it.sleepHours }
        if (sleepValues.isEmpty()) return null
        val average = sleepValues.average()
        val averageText = String.format(java.util.Locale.US, "%.1f", average)
        return GroundedEvidenceUiModel(
            title = "평균 수면시간",
            valueText = "$averageText 시간",
            statusLabel = "기록 경향",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "사용자가 입력한 수면시간의 평균입니다. 현재는 출처가 확정된 권고 기준이 없어 기록 경향만 표시합니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 수면 기록 ${sleepValues.size}건",
            verifiedNumbers = listOf(averageText, sleepValues.size.toString())
        )
    }

    private fun addStressEvidence(records: List<LifestyleRecord>): GroundedEvidenceUiModel? {
        val stressValues = records.mapNotNull { it.stressLevel }
        if (stressValues.isEmpty()) return null
        val average = stressValues.average()
        val averageText = String.format(java.util.Locale.US, "%.1f", average)
        return GroundedEvidenceUiModel(
            title = "평균 스트레스 기록",
            valueText = "$averageText / 5",
            statusLabel = "기록 경향",
            status = EvidenceStatus.NEUTRAL,
            interpretation = "사용자가 기록한 주관적 스트레스 점수의 평균입니다. 의학적 진단이나 위험 판정에는 사용하지 않습니다.",
            sourceType = EvidenceSourceType.USER_RECORDS,
            sourceDocument = "앱에 저장된 스트레스 기록 ${stressValues.size}건",
            verifiedNumbers = listOf(averageText, "5", stressValues.size.toString())
        )
    }
}
