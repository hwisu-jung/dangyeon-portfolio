package com.example.data.clinical.evaluation

import com.example.data.clinical.reference.common.Diagnosis
import com.example.data.clinical.reference.common.MeasurementContext
import com.example.data.clinical.reference.common.NumericRange
import com.example.data.clinical.reference.common.Population
import com.example.data.clinical.reference.common.PregnancyStatus
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.common.SelfMonitoringPopulationVariant
import com.example.data.clinical.reference.common.SelfMonitoringRule
import com.example.data.clinical.reference.common.SelfMonitoringRuleType
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import kotlinx.serialization.json.jsonPrimitive

class SelfMonitoringEvaluator(
    private val repository: SelfMonitoringReferenceRepository,
    private val catalog: ReferenceCatalog
) {
    fun evaluate(input: SelfMonitoringMeasurementInput): SelfMonitoringEvaluationResult {
        if (input.domain != SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE) {
            return rejected(
                SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN,
                "domain",
                "자가혈당 측정 모세혈관 혈당 이외의 측정 영역은 지원하지 않습니다."
            )
        }
        if (!input.value.isFinite() || input.value < 0.0) {
            return rejected(
                SelfMonitoringEvaluationErrorCode.INVALID_INPUT,
                "value",
                "혈당 수치는 0 이상의 유한한 숫자여야 합니다."
            )
        }
        if (input.unit != supportedUnit) {
            return rejected(
                SelfMonitoringEvaluationErrorCode.UNIT_MISMATCH,
                "unit",
                "측정 단위는 $supportedUnit 이어야 합니다."
            )
        }
        val variant = catalog.selfMonitoring.populationVariants.singleOrNull {
            matches(input.population, it.population)
        } ?: return rejected(
            SelfMonitoringEvaluationErrorCode.UNSUPPORTED_POPULATION,
            "population",
            "지원되는 성인 비임신 당뇨병 인구집단만 적용할 수 있습니다."
        )

        val target = when (input.measurementContext) {
            SelfMonitoringMeasurementContext.FASTING ->
                resolveSingleTarget(variant, variant.ruleBindings.fastingTargetRuleId, MeasurementContext.FASTING, input.value)
            SelfMonitoringMeasurementContext.PREMEAL ->
                resolveSingleTarget(variant, variant.ruleBindings.premealTargetRuleId, MeasurementContext.PREMEAL, input.value)
            SelfMonitoringMeasurementContext.POSTMEAL_2H ->
                resolvePostmealTarget(variant, input.value)
            SelfMonitoringMeasurementContext.UNSUPPORTED -> return rejected(
                SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT,
                "measurementContext",
                "지원하지 않는 자가혈당 측정 시점입니다."
            )
        }
        val targetSelection = when (target) {
            is TargetResolution.Found -> target
            TargetResolution.None -> null
            is TargetResolution.Rejected -> return target.rejection
        }
        val safetyLevel2 = when (val resolution = resolveRule(
            variant,
            variant.ruleBindings.hypoglycemiaLevel2RuleId,
            SelfMonitoringRuleType.SAFETY_ASSESSMENT,
            MeasurementContext.ANY_SUPPORTED_CONTEXT
        )) {
            is RuleResolution.Found -> resolution.rule
            is RuleResolution.Rejected -> return resolution.rejection
        }
        val safetyLevel1 = when (val resolution = resolveRule(
            variant,
            variant.ruleBindings.hypoglycemiaLevel1RuleId,
            SelfMonitoringRuleType.SAFETY_ASSESSMENT,
            MeasurementContext.ANY_SUPPORTED_CONTEXT
        )) {
            is RuleResolution.Found -> resolution.rule
            is RuleResolution.Rejected -> return resolution.rejection
        }
        val safetyRules = listOf(safetyLevel2, safetyLevel1)
        val safetyRule = safetyRules.firstOrNull { matches(input.value, it) }
        val safetyAssessment = if (safetyRule == null) {
            SafetyAssessment.NO_HYPOGLYCEMIA_ALERT
        } else {
            safetyRule.outcome.toSafetyAssessment() ?: return referenceFailure()
        }

        return SelfMonitoringEvaluationResult.Evaluated(
            SelfMonitoringEvaluation(
                targetComparison = targetSelection?.comparison ?: TargetComparison.NO_ACTIVE_TARGET,
                safetyAssessment = safetyAssessment,
                matchedRuleIds = MatchedSelfMonitoringRuleIds(
                    targetRuleId = targetSelection?.rule?.ruleId,
                    safetyRuleId = safetyRule?.ruleId
                ),
                sourceIds = listOfNotNull(targetSelection?.rule, safetyRule)
                    .flatMap(SelfMonitoringRule::sourceIds)
                    .distinct(),
                unit = supportedUnit,
                individualizationCaution = variant.individualizationNotice,
                targetCriterion = targetSelection?.rule?.toCriterion(supportedUnit),
                safetyCriteria = safetyRules.map { it.toCriterion(supportedUnit) }
            )
        )
    }

    private fun resolveSingleTarget(
        variant: SelfMonitoringPopulationVariant,
        ruleId: String?,
        context: MeasurementContext,
        value: Double
    ): TargetResolution =
        if (ruleId == null) {
            TargetResolution.None
        } else {
            when (val resolution = resolveRule(variant, ruleId, SelfMonitoringRuleType.TARGET_COMPARISON, context)) {
                is RuleResolution.Found -> TargetResolution.Found(
                    resolution.rule,
                    targetComparison(value, resolution.rule) ?: return TargetResolution.Rejected(referenceFailure())
                )
                is RuleResolution.Rejected -> TargetResolution.Rejected(resolution.rejection)
            }
        }

    private fun resolvePostmealTarget(variant: SelfMonitoringPopulationVariant, value: Double): TargetResolution {
        val preferred = when (val resolution = resolveRule(
            variant,
            variant.ruleBindings.postmeal2hPreferredTargetRuleId,
            SelfMonitoringRuleType.TARGET_COMPARISON,
            MeasurementContext.POSTMEAL_2H
        )) {
            is RuleResolution.Found -> resolution.rule
            is RuleResolution.Rejected -> return TargetResolution.Rejected(resolution.rejection)
        }
        val acceptableId = variant.ruleBindings.postmeal2hAcceptableTargetRuleId
        val acceptable = if (acceptableId == null) {
            null
        } else {
            when (val resolution = resolveRule(
                variant,
                acceptableId,
                SelfMonitoringRuleType.TARGET_COMPARISON,
                MeasurementContext.POSTMEAL_2H
            )) {
                is RuleResolution.Found -> resolution.rule
                is RuleResolution.Rejected -> return TargetResolution.Rejected(resolution.rejection)
            }
        }
        val selected = if (acceptable != null && isAbove(value, preferred.threshold)) acceptable else preferred
        return TargetResolution.Found(
            selected,
            targetComparison(value, selected) ?: return TargetResolution.Rejected(referenceFailure())
        )
    }

    private fun resolveRule(
        variant: SelfMonitoringPopulationVariant,
        ruleId: String,
        requiredType: SelfMonitoringRuleType,
        requiredContext: MeasurementContext
    ): RuleResolution = when (val lookup = repository.findRule(ruleId)) {
        is ReferenceLookupResult.Found -> lookup.value.takeIf { rule ->
            rule.ruleType == requiredType &&
                rule.measurementContext == requiredContext &&
                rule.population == variant.population &&
                rule.sourceIds.isNotEmpty() &&
                (requiredType != SelfMonitoringRuleType.SAFETY_ASSESSMENT || rule.outcome.toSafetyAssessment() != null)
        }?.let(RuleResolution::Found) ?: RuleResolution.Rejected(referenceFailure())
        is ReferenceLookupResult.NotFound,
        is ReferenceLookupResult.DomainFailure -> RuleResolution.Rejected(referenceFailure())
    }

    private fun matches(value: Double, rule: SelfMonitoringRule): Boolean =
        matches(value, rule.threshold.min, rule.threshold.minInclusive, rule.threshold.max, rule.threshold.maxInclusive)

    private fun matches(
        value: Double,
        minimum: Double?,
        minimumInclusive: Boolean,
        maximum: Double?,
        maximumInclusive: Boolean
    ): Boolean =
        (minimum == null || value > minimum || (minimumInclusive && value == minimum)) &&
            (maximum == null || value < maximum || (maximumInclusive && value == maximum))

    private fun targetComparison(value: Double, rule: SelfMonitoringRule): TargetComparison? =
        targetOutcome(value, rule)?.toTargetComparison()

    private fun targetOutcome(value: Double, rule: SelfMonitoringRule): String? = when {
        matches(value, rule) -> rule.outcomes?.get("within")?.jsonPrimitive?.content
        isBelow(value, rule.threshold) -> rule.outcomes?.get("below")?.jsonPrimitive?.content
        isAbove(value, rule.threshold) -> rule.outcomes?.get("above")?.jsonPrimitive?.content
        else -> null
    }

    private fun isBelow(value: Double, range: NumericRange): Boolean =
        range.min != null && (value < range.min || (!range.minInclusive && value == range.min))

    private fun isAbove(value: Double, range: NumericRange): Boolean =
        range.max != null && (value > range.max || (!range.maxInclusive && value == range.max))

    private fun matches(input: SelfMonitoringPopulation, rulePopulation: Population): Boolean =
        input.ageGroup == rulePopulation.ageGroup &&
            input.diagnosis == rulePopulation.diagnosis.toInputDiagnosis() &&
            input.pregnancyStatus == rulePopulation.pregnancyStatus.toInputPregnancyStatus()

    private fun String?.toSafetyAssessment(): SafetyAssessment? = when (this) {
        "CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA" -> SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA
        "HYPOGLYCEMIA_ALERT" -> SafetyAssessment.HYPOGLYCEMIA_ALERT
        else -> null
    }

    private fun String.toTargetComparison(): TargetComparison? = when (this) {
        "WITHIN_GENERAL_TARGET" -> TargetComparison.WITHIN_GENERAL_TARGET
        "WITHIN_GENERAL_UPPER_TARGET" -> TargetComparison.WITHIN_GENERAL_UPPER_TARGET
        "BELOW_GENERAL_TARGET" -> TargetComparison.BELOW_GENERAL_TARGET
        "ABOVE_GENERAL_TARGET" -> TargetComparison.ABOVE_GENERAL_TARGET
        else -> null
    }

    private fun rejected(
        code: SelfMonitoringEvaluationErrorCode,
        field: String,
        message: String
    ) = SelfMonitoringEvaluationResult.Rejected(code, field, message)

    private fun referenceFailure() = rejected(
        SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE,
        "reference.ruleId",
        "자가혈당 기준 규칙이 완전하지 않거나 적용 조건과 일치하지 않습니다."
    )

    private fun SelfMonitoringRule.toCriterion(unit: String) = AppliedClinicalCriterion(
        ruleId = ruleId,
        min = threshold.min,
        minInclusive = threshold.minInclusive,
        max = threshold.max,
        maxInclusive = threshold.maxInclusive,
        unit = unit,
        sourceIds = sourceIds.toList()
    )

    private val supportedUnit: String
        get() = catalog.selfMonitoring.measurement["unit"]?.jsonPrimitive?.content
            ?: throw IllegalStateException("Active self-monitoring measurement unit is unavailable")

    private sealed interface TargetResolution {
        data class Found(val rule: SelfMonitoringRule, val comparison: TargetComparison?) : TargetResolution
        data object None : TargetResolution
        data class Rejected(val rejection: SelfMonitoringEvaluationResult.Rejected) : TargetResolution
    }

    private sealed interface RuleResolution {
        data class Found(val rule: SelfMonitoringRule) : RuleResolution
        data class Rejected(val rejection: SelfMonitoringEvaluationResult.Rejected) : RuleResolution
    }
}

private fun Diagnosis.toInputDiagnosis(): SelfMonitoringDiagnosis? = when (this) {
    Diagnosis.TYPE_1_DIABETES -> SelfMonitoringDiagnosis.TYPE_1_DIABETES
    Diagnosis.TYPE_2_DIABETES -> SelfMonitoringDiagnosis.TYPE_2_DIABETES
    Diagnosis.TYPE_1_OR_TYPE_2_DIABETES,
    Diagnosis.DIAGNOSED_DIABETES -> null
}

private fun PregnancyStatus.toInputPregnancyStatus(): SelfMonitoringPregnancyStatus? = when (this) {
    PregnancyStatus.NOT_PREGNANT -> SelfMonitoringPregnancyStatus.NOT_PREGNANT
    PregnancyStatus.PREGNANCY_STATUS_UNSPECIFIED -> null
}
