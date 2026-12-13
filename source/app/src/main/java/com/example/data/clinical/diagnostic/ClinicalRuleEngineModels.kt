package com.example.data.clinical.diagnostic

data class ClinicalMeasurementInput(
    val testKey: String,
    val value: Double,
    val unit: String,
    val measurementContext: ClinicalMeasurementContext
)

data class ClinicalMeasurementContext(
    val fastingHours: Int? = null,
    val glucoseLoadGrams: Int? = null,
    val minutesAfterLoad: Int? = null,
    val ordinaryMealResult: Boolean? = null,
    val standardizedAssay: Boolean? = null
)

enum class ClinicalEvaluationErrorCode {
    INVALID_INPUT,
    UNSUPPORTED_TEST,
    UNSUPPORTED_MEASUREMENT_CONTEXT,
    UNIT_MISMATCH,
    NO_MATCHING_RULE,
    INPUT_CONFIRMATION_REQUIRED
}

enum class ClinicalSafetyNoticeCode {
    SINGLE_RESULT_NOT_DIAGNOSIS
}

sealed interface ClinicalEvaluation {
    data class Evaluated(
        val input: ClinicalMeasurementInput,
        val resultCode: String,
        val clinicalLabel: String,
        val displayLabel: String,
        val matchedRuleId: String,
        val sourceIds: List<String>,
        val safetyNoticeCode: ClinicalSafetyNoticeCode,
        val safetyMessage: String,
        val medicalReviewRequired: Boolean
    ) : ClinicalEvaluation

    data class Rejected(
        val code: ClinicalEvaluationErrorCode,
        val field: String,
        val message: String
    ) : ClinicalEvaluation
}
