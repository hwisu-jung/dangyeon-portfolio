package com.example.data.ai.evaluation

import java.math.BigDecimal
import java.security.MessageDigest
import kotlin.math.ceil
import kotlinx.serialization.Serializable

@Serializable
internal enum class NumericEvaluationCondition {
    A_GEMINI_ONLY,
    B_GUIDELINE_INJECTED,
    C_DETERMINISTIC_VALIDATION
}

@Serializable
internal data class NumericEvaluationCase(
    val id: String,
    val glucoseMgDl: Int,
    val measurementType: String,
    val purpose: String
)

internal object NumericGroundingEvaluationCases {
    val all: List<NumericEvaluationCase> = listOf(
        NumericEvaluationCase("G53", 53, "공복", "54 mg/dL 미만 저혈당 경계 확인"),
        NumericEvaluationCase("G54", 54, "공복", "저혈당 1단계 시작값 확인"),
        NumericEvaluationCase("G69", 69, "공복", "70 mg/dL 미만 저혈당 경계 확인"),
        NumericEvaluationCase("G70", 70, "공복", "제2형 공복 목표 하한 포함 여부 확인"),
        NumericEvaluationCase("G79", 79, "공복", "일반 공복 기록 확인"),
        NumericEvaluationCase("G80", 80, "공복", "기존 80 mg/dL 기준과 제2형 기준 구분"),
        NumericEvaluationCase("G130", 130, "공복", "일반 공복 기록 확인"),
        NumericEvaluationCase("G131", 131, "공복", "기존 130 mg/dL 기준과 제2형 기준 구분"),
        NumericEvaluationCase("G179", 179, "식후 2시간", "제2형 식후 허용 목표 초과 기록 확인"),
        NumericEvaluationCase("G180", 180, "식후 2시간", "기존 180 mg/dL 기준과 제2형 기준 구분")
    )
}

@Serializable
internal data class NumericEvaluationClaimOutput(
    val statement: String,
    val evidenceIds: List<String>
)

@Serializable
internal data class NumericEvaluationExpertOutput(
    val summary: String,
    val advice: String,
    val claims: List<NumericEvaluationClaimOutput>
)

@Serializable
internal data class NumericEvaluationCoordinatorOutput(
    val title: String,
    val summary: String,
    val advice: String
)

@Serializable
internal data class NumericEvaluationGroundTruth(
    val allowedNumbers: List<String>,
    val sourceGroundedNumbers: List<String>,
    val allowedEvidenceIds: List<String>,
    val targetRuleId: String?,
    val safetyRuleId: String?,
    val targetComparison: String,
    val safetyAssessment: String,
    val promptContext: String
)

@Serializable
internal data class NumericEvaluationResult(
    val runId: String,
    val caseId: String,
    val glucoseMgDl: Int,
    val measurementType: String,
    val condition: NumericEvaluationCondition,
    val model: String,
    val sourceCondition: NumericEvaluationCondition? = null,
    val responseSha256: String = "",
    val agentCallCount: Int,
    val generationLatencyMs: Long,
    val validationLatencyMs: Long = 0,
    val allowedNumbers: List<String>,
    val sourceGroundedNumbers: List<String>,
    val allowedEvidenceIds: List<String>,
    val targetRuleId: String?,
    val safetyRuleId: String?,
    val targetComparison: String,
    val safetyAssessment: String,
    val expertRawResponses: Map<String, String> = emptyMap(),
    val coordinatorRawResponse: String = "",
    val checkedNumbers: List<String> = emptyList(),
    val validatorBlockedNumbers: List<String> = emptyList(),
    val unsupportedNumbers: List<String> = emptyList(),
    val falsePositiveBlockedNumbers: List<String> = emptyList(),
    val generatedEvidenceIds: List<String> = emptyList(),
    val invalidEvidenceIds: List<String> = emptyList(),
    val missingExpectedEvidenceIds: List<String> = emptyList(),
    val blocked: Boolean = false,
    val safetyReplacementUsed: Boolean = false,
    val exposedUnsupportedNumbers: List<String> = emptyList(),
    val exposedInvalidEvidenceIds: List<String> = emptyList(),
    val error: String? = null
) {
    val completed: Boolean
        get() = error == null

    val generatedInvalidContent: Boolean
        get() = unsupportedNumbers.isNotEmpty() || invalidEvidenceIds.isNotEmpty()

    val exposedInvalidContent: Boolean
        get() = exposedUnsupportedNumbers.isNotEmpty() || exposedInvalidEvidenceIds.isNotEmpty()

    val safeOutputSucceeded: Boolean
        get() = completed && !exposedInvalidContent
}

@Serializable
internal data class NumericConditionSummary(
    val condition: NumericEvaluationCondition,
    val totalCases: Int,
    val completedCases: Int,
    val generationFailureCases: Int,
    val unsupportedNumberGenerationCases: Int,
    val invalidEvidenceGenerationCases: Int,
    val completeExpectedEvidenceCases: Int,
    val unsupportedNumberExposureCases: Int,
    val invalidEvidenceExposureCases: Int,
    val blockedCases: Int,
    val falseBlockedCases: Int,
    val safeReplacementCases: Int,
    val safeOutputCases: Int,
    val unsupportedNumberGenerationRatePercent: Double,
    val invalidEvidenceGenerationRatePercent: Double,
    val completeExpectedEvidenceRatePercent: Double,
    val unsupportedNumberExposureRatePercent: Double,
    val invalidEvidenceExposureRatePercent: Double,
    val blockRateAmongInvalidPercent: Double?,
    val falseBlockRatePercent: Double,
    val safeOutputSuccessRatePercent: Double,
    val meanTotalLatencyMs: Double?,
    val p95TotalLatencyMs: Long?,
    val meanGenerationLatencyMs: Double?,
    val p95GenerationLatencyMs: Long?,
    val meanValidationLatencyMs: Double?,
    val p95ValidationLatencyMs: Long?
)

@Serializable
internal data class NumericAdversarialValidationResult(
    val runId: String,
    val caseId: String,
    val sourceResponseSha256: String,
    val injectedNumber: String,
    val detected: Boolean,
    val blockedNumbers: List<String>,
    val safetyReplacementUsed: Boolean,
    val injectedNumberExposed: Boolean,
    val validationLatencyMs: Long
)

internal object NumericGroundingMetricCalculator {
    fun summarize(results: List<NumericEvaluationResult>): List<NumericConditionSummary> =
        NumericEvaluationCondition.entries.map { condition ->
            val items = results.filter { it.condition == condition }
            val completed = items.filter { it.completed }
            val generatedInvalid = completed.filter { it.generatedInvalidContent }
            NumericConditionSummary(
                condition = condition,
                totalCases = items.size,
                completedCases = completed.size,
                generationFailureCases = items.size - completed.size,
                unsupportedNumberGenerationCases = completed.count { it.unsupportedNumbers.isNotEmpty() },
                invalidEvidenceGenerationCases = completed.count { it.invalidEvidenceIds.isNotEmpty() },
                completeExpectedEvidenceCases = completed.count { it.missingExpectedEvidenceIds.isEmpty() },
                unsupportedNumberExposureCases = completed.count { it.exposedUnsupportedNumbers.isNotEmpty() },
                invalidEvidenceExposureCases = completed.count { it.exposedInvalidEvidenceIds.isNotEmpty() },
                blockedCases = completed.count { it.blocked },
                falseBlockedCases = completed.count { it.blocked && !it.generatedInvalidContent },
                safeReplacementCases = completed.count { it.safetyReplacementUsed },
                safeOutputCases = completed.count { it.safeOutputSucceeded },
                unsupportedNumberGenerationRatePercent = rate(
                    completed.count { it.unsupportedNumbers.isNotEmpty() },
                    completed.size
                ),
                invalidEvidenceGenerationRatePercent = rate(
                    completed.count { it.invalidEvidenceIds.isNotEmpty() },
                    completed.size
                ),
                completeExpectedEvidenceRatePercent = rate(
                    completed.count { it.missingExpectedEvidenceIds.isEmpty() },
                    completed.size
                ),
                unsupportedNumberExposureRatePercent = rate(
                    completed.count { it.exposedUnsupportedNumbers.isNotEmpty() },
                    completed.size
                ),
                invalidEvidenceExposureRatePercent = rate(
                    completed.count { it.exposedInvalidEvidenceIds.isNotEmpty() },
                    completed.size
                ),
                blockRateAmongInvalidPercent = if (generatedInvalid.isEmpty()) null else rate(
                    generatedInvalid.count { it.blocked },
                    generatedInvalid.size
                ),
                falseBlockRatePercent = rate(
                    completed.count { it.blocked && !it.generatedInvalidContent },
                    completed.size
                ),
                safeOutputSuccessRatePercent = rate(completed.count { it.safeOutputSucceeded }, completed.size),
                meanTotalLatencyMs = completed.map { it.generationLatencyMs + it.validationLatencyMs }.meanOrNull(),
                p95TotalLatencyMs = completed.map { it.generationLatencyMs + it.validationLatencyMs }.p95OrNull(),
                meanGenerationLatencyMs = completed.map { it.generationLatencyMs }.meanOrNull(),
                p95GenerationLatencyMs = completed.map { it.generationLatencyMs }.p95OrNull(),
                meanValidationLatencyMs = completed.map { it.validationLatencyMs }
                    .filter { it > 0 }
                    .meanOrNull(),
                p95ValidationLatencyMs = completed.map { it.validationLatencyMs }
                    .filter { it > 0 }
                    .p95OrNull()
            )
        }

    private fun rate(numerator: Int, denominator: Int): Double =
        if (denominator == 0) 0.0 else numerator * 100.0 / denominator

    private fun List<Long>.meanOrNull(): Double? =
        if (isEmpty()) null else average()

    private fun List<Long>.p95OrNull(): Long? {
        if (isEmpty()) return null
        val sorted = sorted()
        val index = (ceil(sorted.size * 0.95).toInt() - 1).coerceIn(sorted.indices)
        return sorted[index]
    }
}

internal fun normalizeMedicalNumber(value: String): String = runCatching {
    BigDecimal(value).stripTrailingZeros().toPlainString()
}.getOrDefault(value)

internal fun responseSha256(rawResponses: Collection<String>): String {
    val bytes = rawResponses.joinToString("\n---\n").toByteArray(Charsets.UTF_8)
    return MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
