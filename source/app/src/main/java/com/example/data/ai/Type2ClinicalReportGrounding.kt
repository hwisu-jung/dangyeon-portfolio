package com.example.data.ai

import com.example.data.clinical.ClinicalGroundingFacade
import com.example.data.clinical.ClinicalGroundingInput
import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.NumericRange
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.SelfMonitoringPopulationVariant
import com.example.data.clinical.reference.common.SelfMonitoringRuleType
import com.example.data.clinical.report.ClinicalGroundingResult
import com.example.data.clinical.report.GroundedClinicalCriterion
import com.example.data.clinical.report.GroundedClinicalContext
import com.example.data.local.entity.GlucoseRecord

/**
 * 기존 기록 기반 리포트와 임상 근거 모듈을 잇는 결정적 키 기반 RAG 어댑터.
 *
 * 화면이나 Gemini가 직접 목표 범위를 고르지 않도록 모든 지원 혈당 기록을
 * [ClinicalGroundingFacade]에 먼저 통과시킨 뒤, 승인된 규칙과 출처만 전달한다.
 */
internal object Type2ClinicalReportGrounding {
    fun prepare(
        records: List<GlucoseRecord>,
        facade: ClinicalGroundingFacade,
        catalog: ReferenceCatalog
    ): Type2GroundingBundle {
        val evaluations = records.mapNotNull { record ->
            val measurementContext = record.measurementType.toGroundingContext() ?: return@mapNotNull null
            val result = facade.evaluate(
                ClinicalGroundingInput(
                    measurement = SelfMonitoringMeasurementInput(
                        value = record.glucoseValue.toDouble(),
                        unit = GLUCOSE_UNIT,
                        domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
                        measurementContext = measurementContext,
                        population = TYPE_2_ADULT_POPULATION
                    )
                )
            )
            when (result) {
                is ClinicalGroundingResult.Ready -> GroundedRecordEvaluation(result.context)
                else -> null
            }
        }

        val targetVariant = evaluations.firstNotNullOfOrNull { evaluation ->
            val ruleId = evaluation.context.evaluation.targetRuleId ?: return@firstNotNullOfOrNull null
            catalog.selfMonitoring.populationVariants.singleOrNull { variant ->
                variant.rules.any { it.ruleId == ruleId }
            }
        }
        val targetEvidence = targetVariant
            ?.targetEvidencePlans(evaluations)
            .orEmpty()
            .mapNotNull { (ruleId, matchedEvaluations) ->
                catalog.toTargetReportEvidence(ruleId, matchedEvaluations)
            }

        val matchedSafetyEvidence = evaluations
            .mapNotNull { evaluation ->
                evaluation.context.evaluation.safetyRuleId?.let { it to evaluation }
            }
            .groupBy({ it.first }, { it.second })
            .mapNotNull { (ruleId, matchedEvaluations) ->
                val criterion = matchedEvaluations.first().context.evaluation.safetyCriteria
                    .firstOrNull { it.ruleId == ruleId }
                    ?: return@mapNotNull null
                catalog.toReportEvidence(criterion, matchedEvaluations)
            }

        val evidence = targetEvidence + matchedSafetyEvidence
        return Type2GroundingBundle(
            evidence = evidence,
            evaluations = evaluations,
            promptContext = buildPromptContext(evaluations, evidence),
            allowedNumbers = buildAllowedNumbers(evaluations, evidence),
            allowedEvidenceIds = evidence.mapTo(linkedSetOf()) { it.key }
        )
    }

    private fun buildPromptContext(
        evaluations: List<GroundedRecordEvaluation>,
        evidence: List<ReportEvidence>
    ): String = buildString {
        appendLine("[대상 인구] 제2형 당뇨병 성인 · 비임신")
        SelfMonitoringMeasurementContext.entries
            .filterNot { it == SelfMonitoringMeasurementContext.UNSUPPORTED }
            .forEach { context ->
                val items = evaluations.filter { it.context.measurement.measurementContext == context }
                if (items.isNotEmpty()) {
                    val within = items.count { it.targetComparison.isWithinTarget() }
                    val above = items.count { it.targetComparison == TargetComparison.ABOVE_GENERAL_TARGET }
                    val below = items.count { it.targetComparison == TargetComparison.BELOW_GENERAL_TARGET }
                    appendLine(
                        "[제2형 판정 ${context.displayLabel()}] 기록 ${items.size}건 · 일반 목표 안 $within 건 · 높음 $above 건 · 낮음 $below 건"
                    )
                }
            }
        evidence.forEach { item ->
            append("[근거 ID=${item.key}] ${item.label} ${item.referenceValue} ${item.unit}")
            append(" · ${item.sourceTitle} · PDF ${item.sourcePage}쪽")
            item.printedPage?.let { append(" · 책자 표기 ${it}쪽") }
            item.sourceSection?.let { append(" · $it") }
            item.sourceTable?.let { append(" · $it") }
            appendLine()
        }
        evaluations.firstOrNull()?.context?.evaluation?.individualizationCaution?.let {
            appendLine("[개별화 주의] $it")
        }
    }.trim()

    private fun buildAllowedNumbers(
        evaluations: List<GroundedRecordEvaluation>,
        evidence: List<ReportEvidence>
    ): Set<String> = buildSet {
        evaluations.groupBy { it.context.measurement.measurementContext }.values.forEach { items ->
            add(items.size.toString())
            add(items.count { it.targetComparison.isWithinTarget() }.toString())
            add(items.count { it.targetComparison == TargetComparison.ABOVE_GENERAL_TARGET }.toString())
            add(items.count { it.targetComparison == TargetComparison.BELOW_GENERAL_TARGET }.toString())
        }
        evidence.forEach { item ->
            Regex("\\d+(?:\\.\\d+)?").findAll(item.referenceValue).forEach { add(it.value) }
        }
    }

    private fun String.toGroundingContext(): SelfMonitoringMeasurementContext? = when {
        this == "공복" -> SelfMonitoringMeasurementContext.FASTING
        this == "식전" -> SelfMonitoringMeasurementContext.PREMEAL
        contains("식후 2시간") -> SelfMonitoringMeasurementContext.POSTMEAL_2H
        else -> null
    }

    private fun ReferenceCatalog.displayLabelFor(ruleId: String): String =
        selfMonitoring.populationVariants
            .asSequence()
            .flatMap { it.rules.asSequence() }
            .singleOrNull { it.ruleId == ruleId }
            ?.displayLabel
            ?: error("출처 표시명이 등록되지 않은 자가혈당 규칙입니다: $ruleId")

    private fun ReferenceCatalog.selfMonitoringAssetPath(): String =
        document.datasets.single { it.datasetId == selfMonitoring.datasetId }.assetPath

    private fun ReferenceCatalog.toReportEvidence(
        criterion: GroundedClinicalCriterion,
        evaluations: List<GroundedRecordEvaluation>
    ): ReportEvidence? {
        val variant = selfMonitoring.populationVariants.singleOrNull { populationVariant ->
            populationVariant.rules.any { it.ruleId == criterion.ruleId }
        } ?: return null
        val rule = variant.rules.singleOrNull { it.ruleId == criterion.ruleId } ?: return null
        val sourceId = rule.sourceIds.firstOrNull() ?: return null
        val source = document.sources.firstOrNull { it.sourceId == sourceId } ?: return null
        val values = evaluations.map { it.context.measurement.value.toDouble() }
        val averageValue = values.average().toDisplayNumber(maximumFractionDigits = 1)
        val targetComparisons = if (rule.ruleType == SelfMonitoringRuleType.TARGET_COMPARISON) {
            values.map { rule.threshold.compareTarget(it) }
        } else {
            evaluations.map { it.targetComparison }
        }
        val withinCount = targetComparisons.count { it.isWithinTarget() }
        val aboveCount = targetComparisons.count { it == TargetComparison.ABOVE_GENERAL_TARGET }
        val belowCount = targetComparisons.count { it == TargetComparison.BELOW_GENERAL_TARGET }
        val measurementContext = rule.measurementContext.toDisplayText(rule.timingAnchor)
        val comparisonSummary = when (rule.ruleType) {
            SelfMonitoringRuleType.TARGET_COMPARISON ->
                "$measurementContext 기록 ${evaluations.size}건의 평균은 $averageValue ${GLUCOSE_UNIT}입니다. " +
                    "일반 목표 ${criterion.rangeText()} ${criterion.unit}와 비교하면 " +
                    "범위 안 $withinCount 건, 높음 $aboveCount 건, 낮음 $belowCount 건입니다."
            SelfMonitoringRuleType.SAFETY_ASSESSMENT ->
                "$measurementContext 기록 중 '${rule.displayLabel}'에 해당한 기록 ${evaluations.size}건을 확인했습니다."
        }
        val guidance = variant.measurementContextGuidance.firstOrNull {
            it.measurementContext == rule.measurementContext
        }

        return ReportEvidence(
            key = criterion.ruleId,
            label = rule.displayLabel,
            referenceValue = criterion.rangeText(),
            unit = criterion.unit,
            sourceTitle = source.documentTitle,
            sourcePage = rule.sourceLocation.pdfPage,
            printedPage = rule.sourceLocation.printedPage,
            sourceUrl = source.sourceUrl,
            sourceId = source.sourceId,
            ruleId = criterion.ruleId,
            sourceSection = rule.sourceLocation.section,
            sourceTable = rule.sourceLocation.table,
            evidenceType = when (rule.ruleType) {
                SelfMonitoringRuleType.TARGET_COMPARISON -> ReportEvidenceType.TARGET_COMPARISON
                SelfMonitoringRuleType.SAFETY_ASSESSMENT -> ReportEvidenceType.SAFETY_CHECK
            },
            sourceDisplayTitle = source.userFacingDocumentTitle(),
            sourcePublisher = source.publisher,
            publishedYear = source.publishedYear,
            targetPopulation = rule.population.toDisplayText(),
            measurementContext = measurementContext,
            applicationRule = rule.threshold.toApplicationRule(GLUCOSE_UNIT),
            recordCount = evaluations.size,
            averageValue = averageValue,
            withinTargetCount = withinCount,
            aboveTargetCount = aboveCount,
            belowTargetCount = belowCount,
            comparisonSummary = comparisonSummary,
            measurementGuidance = guidance?.evidenceSummary.orEmpty(),
            individualizationNotice = variant.individualizationNotice,
            conditionSourcePage = rule.conditionSourceLocation?.pdfPage,
            conditionPrintedPage = rule.conditionSourceLocation?.printedPage,
            conditionSourceSection = rule.conditionSourceLocation?.section,
            sourcePublishedValue = rule.sourceValueProvenance?.toPublishedValue().orEmpty(),
            provenanceNote = rule.sourceValueProvenance?.toDisplayNote().orEmpty(),
            evidenceIds = rule.evidenceIds,
            assetPath = selfMonitoringAssetPath()
        )
    }

    private fun ReferenceCatalog.toTargetReportEvidence(
        ruleId: String,
        evaluations: List<GroundedRecordEvaluation>
    ): ReportEvidence? {
        val rule = selfMonitoring.populationVariants
            .asSequence()
            .flatMap { it.rules.asSequence() }
            .singleOrNull { it.ruleId == ruleId }
            ?: return null
        val criterion = GroundedClinicalCriterion(
            ruleId = rule.ruleId,
            min = rule.threshold.min?.toDisplayNumber(),
            minInclusive = rule.threshold.minInclusive,
            max = rule.threshold.max?.toDisplayNumber(),
            maxInclusive = rule.threshold.maxInclusive,
            unit = GLUCOSE_UNIT,
            sourceIds = rule.sourceIds
        )
        return toReportEvidence(criterion, evaluations)
    }

    private fun SelfMonitoringPopulationVariant.targetEvidencePlans(
        evaluations: List<GroundedRecordEvaluation>
    ): List<Pair<String, List<GroundedRecordEvaluation>>> {
        fun evaluationsFor(context: SelfMonitoringMeasurementContext) = evaluations.filter {
            it.context.measurement.measurementContext == context
        }

        val fasting = evaluationsFor(SelfMonitoringMeasurementContext.FASTING)
        val premeal = evaluationsFor(SelfMonitoringMeasurementContext.PREMEAL)
        val postmeal2h = evaluationsFor(SelfMonitoringMeasurementContext.POSTMEAL_2H)
        return buildList {
            ruleBindings.fastingTargetRuleId
                ?.takeIf { fasting.isNotEmpty() }
                ?.let { add(it to fasting) }
            if (premeal.isNotEmpty()) {
                add(ruleBindings.premealTargetRuleId to premeal)
            }
            if (postmeal2h.isNotEmpty()) {
                add(ruleBindings.postmeal2hPreferredTargetRuleId to postmeal2h)
                ruleBindings.postmeal2hAcceptableTargetRuleId?.let { add(it to postmeal2h) }
            }
        }
    }

    private fun NumericRange.compareTarget(value: Double): TargetComparison {
        val isBelow = min?.let { value < it || (!minInclusive && value == it) } ?: false
        if (isBelow) return TargetComparison.BELOW_GENERAL_TARGET

        val isAbove = max?.let { value > it || (!maxInclusive && value == it) } ?: false
        if (isAbove) return TargetComparison.ABOVE_GENERAL_TARGET

        return TargetComparison.WITHIN_GENERAL_TARGET
    }

    private fun com.example.data.clinical.reference.common.ReferenceSource.userFacingDocumentTitle(): String =
        when (sourceId) {
            "IDF2025-T2-RECOMMENDATIONS" -> "국제당뇨병연맹(IDF) 제2형 당뇨병 진료 권고안"
            "KDA2025-FULL-V9" -> "대한당뇨병학회 당뇨병 진료지침"
            else -> documentTitle
        }

    private fun com.example.data.clinical.reference.common.Population.toDisplayText(): String =
        listOf(
            when (ageGroup) {
                com.example.data.clinical.reference.common.AgeGroup.ADULT -> "성인"
                com.example.data.clinical.reference.common.AgeGroup.AGE_UNSPECIFIED -> "연령 미지정"
            },
            when (diagnosis) {
                com.example.data.clinical.reference.common.Diagnosis.TYPE_2_DIABETES -> "제2형 당뇨병"
                com.example.data.clinical.reference.common.Diagnosis.TYPE_1_DIABETES -> "제1형 당뇨병"
                com.example.data.clinical.reference.common.Diagnosis.TYPE_1_OR_TYPE_2_DIABETES -> "제1형 또는 제2형 당뇨병"
                com.example.data.clinical.reference.common.Diagnosis.DIAGNOSED_DIABETES -> "당뇨병 진단"
            },
            when (pregnancyStatus) {
                com.example.data.clinical.reference.common.PregnancyStatus.NOT_PREGNANT -> "비임신"
                com.example.data.clinical.reference.common.PregnancyStatus.PREGNANCY_STATUS_UNSPECIFIED -> "임신 여부 미지정"
            }
        ).joinToString(" · ")

    private fun com.example.data.clinical.reference.common.MeasurementContext.toDisplayText(
        timingAnchor: com.example.data.clinical.reference.common.TimingAnchor?
    ): String = when (this) {
        com.example.data.clinical.reference.common.MeasurementContext.FASTING -> "공복 자가혈당"
        com.example.data.clinical.reference.common.MeasurementContext.PREMEAL -> "식전 자가혈당"
        com.example.data.clinical.reference.common.MeasurementContext.POSTMEAL_2H ->
            if (timingAnchor == com.example.data.clinical.reference.common.TimingAnchor.MEAL_START) {
                "식사 시작 후 2시간 자가혈당"
            } else {
                "식후 2시간 자가혈당"
            }
        com.example.data.clinical.reference.common.MeasurementContext.ANY_SUPPORTED_CONTEXT -> "지원하는 모든 자가혈당 측정 시점"
    }

    private fun com.example.data.clinical.reference.common.NumericRange.toApplicationRule(unit: String): String = when {
        min != null && max != null ->
            "${min.toDisplayNumber()} $unit ${if (minInclusive) "이상" else "초과"}, " +
                "${max.toDisplayNumber()} $unit ${if (maxInclusive) "이하" else "미만"}를 기준으로 적용"
        min != null -> "${min.toDisplayNumber()} $unit ${if (minInclusive) "이상" else "초과"}를 기준으로 적용"
        max != null -> "${max.toDisplayNumber()} $unit ${if (maxInclusive) "이하" else "미만"}를 기준으로 적용"
        else -> "수치 범위 없음"
    }

    private fun com.example.data.clinical.reference.common.SourceValueProvenance.toPublishedValue(): String =
        "${sourceMin.toDisplayNumber()}–${sourceMax.toDisplayNumber()} $sourceUnit"

    private fun com.example.data.clinical.reference.common.SourceValueProvenance.toDisplayNote(): String =
        "원문이 $sourceUnit 단위와 함께 제시한 $canonicalUnit 병기 값을 그대로 사용했으며, 앱에서 임의 환산하지 않았습니다."

    private fun Double.toDisplayNumber(maximumFractionDigits: Int = 6): String = {
        val rounded = java.math.BigDecimal.valueOf(this)
            .setScale(maximumFractionDigits, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros()
        rounded.toPlainString()
    }()

    private fun com.example.data.clinical.report.GroundedClinicalCriterion.rangeText(): String = when {
        min != null && max != null -> "$min–$max"
        min != null -> if (minInclusive) "$min 이상" else "$min 초과"
        max != null -> if (maxInclusive) "$max 이하" else "$max 미만"
        else -> "범위 없음"
    }

    private fun SelfMonitoringMeasurementContext.displayLabel(): String = when (this) {
        SelfMonitoringMeasurementContext.FASTING -> "공복"
        SelfMonitoringMeasurementContext.PREMEAL -> "식전"
        SelfMonitoringMeasurementContext.POSTMEAL_2H -> "식후 2시간"
        SelfMonitoringMeasurementContext.UNSUPPORTED -> "지원하지 않는 시점"
    }

    private fun TargetComparison.isWithinTarget(): Boolean =
        this == TargetComparison.WITHIN_GENERAL_TARGET ||
            this == TargetComparison.WITHIN_GENERAL_UPPER_TARGET

    private val TYPE_2_ADULT_POPULATION = SelfMonitoringPopulation(
        ageGroup = AgeGroup.ADULT,
        diagnosis = SelfMonitoringDiagnosis.TYPE_2_DIABETES,
        pregnancyStatus = SelfMonitoringPregnancyStatus.NOT_PREGNANT
    )
    private const val GLUCOSE_UNIT = "mg/dL"
}

internal data class Type2GroundingBundle(
    val evidence: List<ReportEvidence>,
    val evaluations: List<GroundedRecordEvaluation>,
    val promptContext: String,
    val allowedNumbers: Set<String>,
    val allowedEvidenceIds: Set<String>
) {
    val supportedRecordCount: Int get() = evaluations.size
    val withinTargetCount: Int get() = evaluations.count { it.targetComparison.isWithinTargetForBundle() }
    val belowTargetCount: Int get() = evaluations.count {
        it.targetComparison == TargetComparison.BELOW_GENERAL_TARGET
    }
    val aboveTargetCount: Int get() = evaluations.count {
        it.targetComparison == TargetComparison.ABOVE_GENERAL_TARGET
    }
    val hypoglycemiaCount: Int get() = evaluations.count {
        it.safetyAssessment != SafetyAssessment.NO_HYPOGLYCEMIA_ALERT
    }
}

internal data class GroundedRecordEvaluation(
    val context: GroundedClinicalContext
) {
    val targetComparison: TargetComparison get() = context.evaluation.targetComparison
    val safetyAssessment: SafetyAssessment get() = context.evaluation.safetyAssessment
}

private fun TargetComparison.isWithinTargetForBundle(): Boolean =
    this == TargetComparison.WITHIN_GENERAL_TARGET ||
        this == TargetComparison.WITHIN_GENERAL_UPPER_TARGET
