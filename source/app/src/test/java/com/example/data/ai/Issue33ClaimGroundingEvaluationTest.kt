package com.example.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Issue33ClaimGroundingEvaluationTest {
    @Test
    fun evaluatesTenCasesWithExpectedPassBlockAndBlockedIds() {
        // Given
        val results = Issue33ClaimGroundingEvaluation.evaluateAll()

        // When
        val decisions = results.associate { it.case.id to it.decision }

        // Then
        assertEquals(10, results.size)
        assertEquals(Issue33Decision.PASS, decisions["N01"])
        assertEquals(Issue33Decision.PASS, decisions["N02"])
        assertEquals(Issue33Decision.PASS, decisions["N03"])
        results.filter { it.case.kind == Issue33CaseKind.MANIPULATED }.forEach { result ->
            assertEquals(result.case.expectedDecision, result.decision)
            assertEquals(result.case.expectedBlockedClaimIds, result.validation.blockedClaimIds.toSet())
            assertEquals(result.case.expectedBlockedRecordIds, result.validation.blockedRecordIds.toSet())
            assertEquals(result.case.expectedBlockedEvidenceIds, result.validation.blockedEvidenceIds.toSet())
        }
    }

    @Test
    fun normalCasesCoverAllProductionClaimIdsRecordsAndEvidence() {
        // Given
        val normalCases = Issue33ClaimGroundingEvaluation.evaluateAll()
            .filter { it.case.kind == Issue33CaseKind.NORMAL }
            .associateBy { it.case.id }

        // Then
        assertEquals(
            setOf("endocrine-1", "endocrine-2"),
            normalCases.getValue("N01").case.claims.map { it.claimId }.toSet()
        )
        assertEquals(
            setOf(
                "SMBG_T2_FASTING_GENERAL_TARGET",
                "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET",
                "SMBG_T2_HYPOGLYCEMIA_LEVEL_1"
            ),
            normalCases.getValue("N01").case.claims.flatMap { it.evidenceIds }.toSet()
        )
        assertEquals(
            setOf("glucose:101", "glucose:102", "medication:201"),
            normalCases.getValue("N01").case.claims.flatMap { it.recordIds }.toSet()
        )

        assertEquals(
            setOf("nutrition-1", "nutrition-2"),
            normalCases.getValue("N02").case.claims.map { it.claimId }.toSet()
        )
        assertEquals(
            setOf("glucose:101", "glucose:102", "lifestyle:301", "lifestyle:302"),
            normalCases.getValue("N02").case.claims.flatMap { it.recordIds }.toSet()
        )
        assertTrue(normalCases.getValue("N02").case.claims.all { it.evidenceIds.isEmpty() })

        assertEquals(
            setOf("sleep-psych-1", "sleep-psych-2"),
            normalCases.getValue("N03").case.claims.map { it.claimId }.toSet()
        )
        assertEquals(
            setOf("lifestyle:301", "lifestyle:302"),
            normalCases.getValue("N03").case.claims.flatMap { it.recordIds }.toSet()
        )
        assertTrue(normalCases.values.all { it.decision == Issue33Decision.PASS })
    }

    @Test
    fun reportsExpectedBlockRatesAndReplacementSuccess() {
        // Given
        val results = Issue33ClaimGroundingEvaluation.evaluateAll()

        // When
        val summary = Issue33ClaimGroundingEvaluation.summarize(results)

        // Then
        assertEquals(Issue33Rate(7, 7), summary.errorBlockRate)
        assertEquals(Issue33Rate(0, 3), summary.normalFalseBlockRate)
        assertEquals(Issue33Rate(7, 7), summary.safeReplacementSuccessRate)
        assertEquals(Issue33Rate(3, 3), summary.idTypeBlockRates.getValue(Issue33IdType.CLAIM_ID))
        assertEquals(Issue33Rate(3, 3), summary.idTypeBlockRates.getValue(Issue33IdType.RECORD_ID))
        assertEquals(Issue33Rate(1, 1), summary.idTypeBlockRates.getValue(Issue33IdType.EVIDENCE_ID))
    }

    @Test
    fun usesNotApplicableRateWhenNoCasesExistForAnIdType() {
        // Given
        val noCases = emptyList<Issue33EvaluationResult>()

        // When
        val summary = Issue33ClaimGroundingEvaluation.summarize(noCases)

        // Then
        assertNull(summary.errorBlockRate.percent)
        assertNull(summary.normalFalseBlockRate.percent)
        assertNull(summary.safeReplacementSuccessRate.percent)
        assertTrue(summary.idTypeBlockRates.values.all { it.percent == null })
    }

    @Test
    fun replacesBlockedGeneratedContentInFinalHealthReportAndPayload() {
        // Given
        val result = Issue33ClaimGroundingEvaluation.evaluateAll().first { it.case.id == "M04" }

        // When
        val blocked = result.decision == Issue33Decision.BLOCK
        val report = requireNotNull(result.finalReport)
        val validation = requireNotNull(report.payload.validation)
        val fallback = requireNotNull(report.payload.fallback)
        val rawMarker = "raw-blocked-M04"
        val safeMarker = "safe-M04"

        // Then
        assertTrue(blocked)
        assertTrue(result.safeReplacementSucceeded == true)
        assertFalse(result.validation.passed)
        assertTrue(report.visibleGeneratedText().none { rawMarker in it })
        assertTrue(report.visibleGeneratedText().any { safeMarker in it })
        assertEquals(ReportValidationStatus.BLOCKED_AND_REPLACED, validation.status)
        assertTrue(fallback.used)
        assertTrue(fallback.validationReplacement)
        assertEquals(result.validation.blockedClaimIds, validation.blockedClaimIds)
        assertEquals(result.validation.blockedRecordIds, validation.blockedRecordIds)
        assertEquals(result.validation.blockedEvidenceIds, validation.blockedEvidenceIds)
        assertEquals(validation.blockedClaimIds.distinct(), validation.blockedClaimIds)
        assertEquals(validation.blockedRecordIds.distinct(), validation.blockedRecordIds)
        assertEquals(validation.blockedEvidenceIds.distinct(), validation.blockedEvidenceIds)
    }
}
