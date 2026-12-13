package com.example.data.clinical.evaluation

import com.example.data.clinical.reference.common.AgeGroup
import kotlinx.serialization.Serializable

@Serializable
enum class SelfMonitoringMeasurementDomain {
    SELF_MONITORING_CAPILLARY_GLUCOSE,
    PLASMA_DIAGNOSTIC_GLUCOSE,
    CONTINUOUS_GLUCOSE_MONITORING
}

@Serializable
enum class SelfMonitoringMeasurementContext {
    FASTING,
    PREMEAL,
    POSTMEAL_2H,
    UNSUPPORTED
}

@Serializable
enum class SelfMonitoringDiagnosis {
    TYPE_1_DIABETES,
    TYPE_2_DIABETES,
    GENERAL_OR_UNKNOWN
}

@Serializable
enum class SelfMonitoringPregnancyStatus {
    NOT_PREGNANT,
    PREGNANT,
    UNKNOWN
}

@Serializable
data class SelfMonitoringPopulation(
    val ageGroup: AgeGroup,
    val diagnosis: SelfMonitoringDiagnosis,
    val pregnancyStatus: SelfMonitoringPregnancyStatus
)

@Serializable
data class SelfMonitoringMeasurementInput(
    val value: Double,
    val unit: String,
    val domain: SelfMonitoringMeasurementDomain,
    val measurementContext: SelfMonitoringMeasurementContext,
    val population: SelfMonitoringPopulation
)

@Serializable
enum class TargetComparison {
    NO_ACTIVE_TARGET,
    WITHIN_GENERAL_TARGET,
    WITHIN_GENERAL_UPPER_TARGET,
    BELOW_GENERAL_TARGET,
    ABOVE_GENERAL_TARGET
}

@Serializable
enum class SafetyAssessment {
    CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA,
    HYPOGLYCEMIA_ALERT,
    NO_HYPOGLYCEMIA_ALERT
}

@Serializable
data class MatchedSelfMonitoringRuleIds(
    val targetRuleId: String? = null,
    val safetyRuleId: String? = null
)

@Serializable
data class AppliedClinicalCriterion(
    val ruleId: String,
    val min: Double?,
    val minInclusive: Boolean,
    val max: Double?,
    val maxInclusive: Boolean,
    val unit: String,
    val sourceIds: List<String>
)

@Serializable
data class SelfMonitoringEvaluation(
    val targetComparison: TargetComparison,
    val safetyAssessment: SafetyAssessment,
    val matchedRuleIds: MatchedSelfMonitoringRuleIds,
    val sourceIds: List<String>,
    val unit: String,
    val individualizationCaution: String,
    val targetCriterion: AppliedClinicalCriterion? = null,
    val safetyCriteria: List<AppliedClinicalCriterion> = emptyList()
)

@Serializable
enum class SelfMonitoringEvaluationErrorCode {
    INVALID_INPUT,
    UNIT_MISMATCH,
    UNSUPPORTED_MEASUREMENT_DOMAIN,
    UNSUPPORTED_MEASUREMENT_CONTEXT,
    UNSUPPORTED_POPULATION,
    NO_MATCHING_RULE,
    REFERENCE_INTEGRITY_FAILURE
}

@Serializable
sealed interface SelfMonitoringEvaluationResult {
    @Serializable
    data class Evaluated(val evaluation: SelfMonitoringEvaluation) : SelfMonitoringEvaluationResult

    @Serializable
    data class Rejected(
        val code: SelfMonitoringEvaluationErrorCode,
        val field: String,
        val message: String
    ) : SelfMonitoringEvaluationResult
}
