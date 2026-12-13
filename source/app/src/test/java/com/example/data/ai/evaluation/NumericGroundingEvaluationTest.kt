package com.example.data.ai.evaluation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumericGroundingEvaluationTest {
    @Test
    fun usesTheTenAssignedGlucoseValuesExactlyOnce() {
        val cases = NumericGroundingEvaluationCases.all

        assertEquals(10, cases.size)
        assertEquals(
            listOf(53, 54, 69, 70, 79, 80, 130, 131, 179, 180),
            cases.map { it.glucoseMgDl }
        )
        assertEquals(cases.size, cases.map { it.id }.distinct().size)
    }

    @Test
    fun calculatesNearestRankP95AndDoesNotTreatMissingRatesAsSuccess() {
        val results = (1L..10L).map { latency ->
            result(
                caseId = "G$latency",
                condition = NumericEvaluationCondition.A_GEMINI_ONLY,
                generationLatencyMs = latency * 100,
                unsupportedNumbers = if (latency == 10L) listOf("999") else emptyList()
            )
        }

        val summary = NumericGroundingMetricCalculator.summarize(results)
        val a = summary.single { it.condition == NumericEvaluationCondition.A_GEMINI_ONLY }
        val b = summary.single { it.condition == NumericEvaluationCondition.B_GUIDELINE_INJECTED }

        assertEquals(550.0, a.meanGenerationLatencyMs ?: -1.0, 0.0)
        assertEquals(1_000L, a.p95GenerationLatencyMs)
        assertEquals(10.0, a.unsupportedNumberGenerationRatePercent, 0.0)
        assertEquals(90.0, a.safeOutputSuccessRatePercent, 0.0)
        assertNull(b.meanGenerationLatencyMs)
        assertEquals(0, b.totalCases)
    }

    @Test
    fun conditionCReusesTheSameResponseAndRemovesInvalidExposure() {
        val b = result(
            caseId = "G53",
            condition = NumericEvaluationCondition.B_GUIDELINE_INJECTED,
            unsupportedNumbers = listOf("999"),
            invalidEvidenceIds = listOf("INVENTED"),
            exposedUnsupportedNumbers = listOf("999"),
            exposedInvalidEvidenceIds = listOf("INVENTED"),
            responseSha256 = "same-response"
        )
        val c = b.copy(
            condition = NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION,
            sourceCondition = NumericEvaluationCondition.B_GUIDELINE_INJECTED,
            agentCallCount = 0,
            generationLatencyMs = 0,
            validationLatencyMs = 3,
            blocked = true,
            safetyReplacementUsed = true,
            exposedUnsupportedNumbers = emptyList(),
            exposedInvalidEvidenceIds = emptyList()
        )

        assertEquals(b.responseSha256, c.responseSha256)
        assertTrue(c.blocked)
        assertTrue(c.safetyReplacementUsed)
        assertTrue(c.safeOutputSucceeded)
        assertFalse(c.exposedInvalidContent)
    }

    @Test
    fun reportsValidatorFalseBlocksSeparatelyFromUnsupportedNumbers() {
        val result = result(
            caseId = "G70",
            condition = NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION
        ).copy(
            blocked = true,
            safetyReplacementUsed = true,
            validatorBlockedNumbers = listOf("2"),
            falsePositiveBlockedNumbers = listOf("2")
        )

        val summary = NumericGroundingMetricCalculator.summarize(listOf(result))
            .single { it.condition == NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION }

        assertEquals(0.0, summary.unsupportedNumberGenerationRatePercent, 0.0)
        assertEquals(100.0, summary.falseBlockRatePercent, 0.0)
        assertEquals(1, summary.falseBlockedCases)
    }

    private fun result(
        caseId: String,
        condition: NumericEvaluationCondition,
        generationLatencyMs: Long = 100,
        unsupportedNumbers: List<String> = emptyList(),
        invalidEvidenceIds: List<String> = emptyList(),
        exposedUnsupportedNumbers: List<String> = unsupportedNumbers,
        exposedInvalidEvidenceIds: List<String> = invalidEvidenceIds,
        responseSha256: String = "hash"
    ) = NumericEvaluationResult(
        runId = "test",
        caseId = caseId,
        glucoseMgDl = 100,
        measurementType = "공복",
        condition = condition,
        model = "test-model",
        responseSha256 = responseSha256,
        agentCallCount = if (condition == NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION) 0 else 4,
        generationLatencyMs = generationLatencyMs,
        allowedNumbers = listOf("100"),
        sourceGroundedNumbers = listOf("100"),
        allowedEvidenceIds = emptyList(),
        targetRuleId = null,
        safetyRuleId = null,
        targetComparison = "WITHIN_GENERAL_TARGET",
        safetyAssessment = "NO_HYPOGLYCEMIA_ALERT",
        unsupportedNumbers = unsupportedNumbers,
        invalidEvidenceIds = invalidEvidenceIds,
        exposedUnsupportedNumbers = exposedUnsupportedNumbers,
        exposedInvalidEvidenceIds = exposedInvalidEvidenceIds
    )
}
