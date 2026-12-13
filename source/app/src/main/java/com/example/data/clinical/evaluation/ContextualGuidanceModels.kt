package com.example.data.clinical.evaluation

import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.NumericRange
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.common.SourceLocation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class GuidanceMeasurementDomain { SELF_MONITORING_CAPILLARY_GLUCOSE, PLASMA_DIAGNOSTIC_GLUCOSE, CONTINUOUS_GLUCOSE_MONITORING }

@Serializable
enum class GuidanceContext { HYPOGLYCEMIA_MANAGEMENT, PRE_EXERCISE, UNSUPPORTED }

@Serializable
enum class GuidanceDiagnosis { DIAGNOSED_DIABETES, UNKNOWN }

@Serializable
enum class GuidancePregnancyStatus { NOT_PREGNANT, PREGNANT, UNKNOWN }

@Serializable
data class GuidancePopulation(val ageGroup: AgeGroup, val diagnosis: GuidanceDiagnosis, val pregnancyStatus: GuidancePregnancyStatus)

@Serializable
enum class ConsciousnessStatus { AWAKE_AND_CAN_SELF_TREAT, CANNOT_SELF_TREAT }

@Serializable
enum class RecoveryStatus { GLUCOSE_RECOVERED, NOT_RECOVERED }

@Serializable
enum class KetoneStatus { MODERATE_OR_LARGE, NONE_OR_TRACE }

@Serializable
enum class ExerciseIntensity { LOW_OR_MODERATE, HIGH }

@Serializable
enum class ExerciseType { AEROBIC, RESISTANCE, MIXED }

@Serializable
enum class InsulinActionStatus { ACTIVE, NOT_ACTIVE }

@Serializable
data class ContextualGuidanceInput(
    val glucoseValue: Double? = null,
    val unit: String,
    val measurementDomain: GuidanceMeasurementDomain,
    val context: GuidanceContext,
    val population: GuidancePopulation,
    val consciousnessStatus: ConsciousnessStatus? = null,
    val insulinOrSecretagogueUse: Boolean? = null,
    val recoveryStatus: RecoveryStatus? = null,
    val insulinUse: Boolean? = null,
    val highHypoglycemiaRisk: Boolean? = null,
    val ketoneStatus: KetoneStatus? = null,
    val exerciseIntensity: ExerciseIntensity? = null,
    val exerciseDurationMinutes: Int? = null,
    val exerciseType: ExerciseType? = null,
    val insulinActionStatus: InsulinActionStatus? = null,
    val exerciseContextConfirmed: Boolean? = null,
    val automaticInsulinDoseRequested: Boolean = false
)

@Serializable
data class AppliedGuidanceCriterion(val conditions: JsonObject, val glucoseThreshold: NumericRange? = null)

@Serializable
data class AppliedContextualGuidance(
    val guidanceId: String,
    val approvedFacts: JsonObject,
    val sourceIds: List<String>,
    val sourceLocation: SourceLocation,
    val criterion: AppliedGuidanceCriterion
)

@Serializable
enum class GuidanceSelectionErrorCode {
    INVALID_INPUT, UNIT_MISMATCH, UNSUPPORTED_MEASUREMENT_DOMAIN, UNSUPPORTED_POPULATION,
    UNSUPPORTED_CONTEXT, AUTOMATIC_INSULIN_DOSE_PROHIBITED, NO_MATCHING_GUIDANCE, REFERENCE_INTEGRITY_FAILURE
}

@Serializable
sealed interface GuidanceSelectionResult {
    @Serializable
    data class Selected(
        val guidanceIds: List<String>,
        val appliedGuidance: List<AppliedContextualGuidance>,
        val sourceIds: List<String>
    ) : GuidanceSelectionResult

    @Serializable
    data class InputRequired(val missingInputs: List<RequiredInput>) : GuidanceSelectionResult

    @Serializable
    data class Unsupported(val code: GuidanceSelectionErrorCode, val field: String, val message: String) : GuidanceSelectionResult
}
