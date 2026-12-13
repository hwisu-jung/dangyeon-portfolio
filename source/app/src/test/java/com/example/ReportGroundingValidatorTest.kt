package com.example

import com.example.data.ai.AgentSynthesis
import com.example.data.ai.ClaimCertainty
import com.example.data.ai.DeterministicClaimValidator
import com.example.data.ai.ReportClaim
import com.example.data.ai.ReportDataQualityEvaluator
import com.example.data.ai.ReportDomain
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportGroundingValidatorTest {
    private val validator = DeterministicClaimValidator()

    @Test
    fun acceptsClaimLinkedToSuppliedRecordAndEvidence() {
        val claim = ReportClaim(
            claimId = "endocrine-1",
            domain = ReportDomain.ENDOCRINE,
            statement = "제공된 공복혈당 기록을 진료지침 참고치와 함께 확인했습니다.",
            recordIds = listOf("glucose:10"),
            evidenceIds = listOf("adult_fasting_target"),
            certainty = ClaimCertainty.CONFIRMED
        )

        val result = validator.validate(
            claims = listOf(claim),
            synthesis = AgentSynthesis(consensusClaimIds = listOf("endocrine-1")),
            allowedRecordIds = setOf("glucose:10"),
            allowedEvidenceIds = setOf("adult_fasting_target")
        )

        assertTrue(result.passed)
    }

    @Test
    fun blocksInventedRecordEvidenceAndCoordinatorClaimIds() {
        val claim = ReportClaim(
            claimId = "nutrition-1",
            domain = ReportDomain.NUTRITION,
            statement = "입력하지 않은 식사 기록을 분석했습니다.",
            recordIds = listOf("lifestyle:invented"),
            evidenceIds = listOf("invented-guideline"),
            certainty = ClaimCertainty.CONFIRMED
        )

        val result = validator.validate(
            claims = listOf(claim),
            synthesis = AgentSynthesis(consensusClaimIds = listOf("coordinator-invented")),
            allowedRecordIds = setOf("lifestyle:1"),
            allowedEvidenceIds = setOf("adult_fasting_target")
        )

        assertFalse(result.passed)
        assertTrue("lifestyle:invented" in result.blockedRecordIds)
        assertTrue("invented-guideline" in result.blockedEvidenceIds)
        assertTrue("coordinator-invented" in result.blockedClaimIds)
    }

    @Test
    fun dataQualityExplainsMissingInputsWithoutBlockingReport() {
        val quality = ReportDataQualityEvaluator.evaluate(
            glucoseRecords = listOf(GlucoseRecord(id = 1, glucoseValue = 120)),
            medicationLogs = emptyList(),
            lifestyleRecords = listOf(LifestyleRecord(id = 1, sleepHours = 6.5f))
        )

        assertFalse(quality.sufficient)
        assertEquals(0, quality.score)
        assertTrue(quality.missingItems.any { it.contains("혈당") })
        assertTrue(quality.missingItems.any { it.contains("복약") })
    }

    @Test
    fun dataQualityPassesWhenCoreRecordsAreRepeated() {
        val quality = ReportDataQualityEvaluator.evaluate(
            glucoseRecords = List(3) { GlucoseRecord(id = (it + 1).toLong(), glucoseValue = 120) },
            medicationLogs = List(3) { MedicationLog(id = (it + 1).toLong(), taken = true) },
            lifestyleRecords = List(3) {
                LifestyleRecord(id = (it + 1).toLong(), sleepHours = 7f, stressLevel = 2)
            }
        )

        assertTrue(quality.sufficient)
        assertEquals(100, quality.score)
        assertTrue(quality.missingItems.isEmpty())
    }
}
