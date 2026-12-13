package com.example.data.ai

import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog

data class ClaimValidationResult(
    val passed: Boolean,
    val blockedClaimIds: List<String>,
    val blockedRecordIds: List<String>,
    val blockedEvidenceIds: List<String>
)

/**
 * Structured output guarantees shape, not truth. This deterministic boundary verifies that every
 * agent claim points only to record/evidence IDs that the app actually supplied.
 */
class DeterministicClaimValidator {
    fun validate(
        claims: List<ReportClaim>,
        synthesis: AgentSynthesis,
        allowedRecordIds: Set<String>,
        allowedEvidenceIds: Set<String>
    ): ClaimValidationResult {
        val duplicateClaimIds = claims.groupingBy { it.claimId }.eachCount()
            .filterValues { it > 1 }.keys
        val knownClaimIds = claims.map { it.claimId }.toSet()
        val blockedRecordIds = claims.flatMap { it.recordIds }
            .filterNot { it in allowedRecordIds }.distinct()
        val blockedEvidenceIds = claims.flatMap { it.evidenceIds }
            .filterNot { it in allowedEvidenceIds }.distinct()
        val malformedClaims = claims.filter { claim ->
            claim.claimId.isBlank() ||
                claim.statement.isBlank() ||
                claim.claimId in duplicateClaimIds ||
                (claim.recordIds.isEmpty() && claim.missingData.isEmpty()) ||
                claim.recordIds.any { it !in allowedRecordIds } ||
                claim.evidenceIds.any { it !in allowedEvidenceIds }
        }.map { it.claimId.ifBlank { "<blank>" } }
        val unknownSynthesisClaims = buildList {
            synthesis.consensusClaimIds.filterNotTo(this) { it in knownClaimIds }
            synthesis.conflicts.flatMap { it.claimIds }.filterNotTo(this) { it in knownClaimIds }
        }
        val blockedClaimIds = (malformedClaims + unknownSynthesisClaims).distinct()
        return ClaimValidationResult(
            passed = blockedClaimIds.isEmpty() && blockedRecordIds.isEmpty() && blockedEvidenceIds.isEmpty(),
            blockedClaimIds = blockedClaimIds,
            blockedRecordIds = blockedRecordIds,
            blockedEvidenceIds = blockedEvidenceIds
        )
    }
}

object ReportDataQualityEvaluator {
    fun evaluate(
        glucoseRecords: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>
    ): ReportDataQuality {
        val sleepCount = lifestyleRecords.count { it.sleepHours != null }
        val stressCount = lifestyleRecords.count { it.stressLevel != null }
        val completedChecks = listOf(
            glucoseRecords.size >= 3,
            medicationLogs.size >= 3,
            sleepCount >= 3,
            stressCount >= 3
        ).count { it }
        val missingItems = buildList {
            if (glucoseRecords.size < 3) add("같은 조건의 혈당 기록 3건 이상")
            if (medicationLogs.size < 3) add("복약 이행 기록 3건 이상")
            if (sleepCount < 3) add("수면 기록 3일 이상")
            if (stressCount < 3) add("스트레스 기록 3일 이상")
        }
        val followUpQuestions = buildList {
            if (glucoseRecords.size < 3) add("같은 측정 조건의 혈당 기록을 더 남길 수 있나요?")
            if (medicationLogs.size < 3) add("예정된 복약을 완료했는지 기록할 수 있나요?")
            if (sleepCount < 3) add("최근 수면시간을 연속해서 기록할 수 있나요?")
            if (stressCount < 3) add("최근 스트레스 정도를 연속해서 기록할 수 있나요?")
        }
        val score = completedChecks * 25
        return ReportDataQuality(
            score = score,
            sufficient = glucoseRecords.size >= 3 && completedChecks >= 3,
            glucoseRecordCount = glucoseRecords.size,
            medicationRecordCount = medicationLogs.size,
            sleepRecordCount = sleepCount,
            stressRecordCount = stressCount,
            missingItems = missingItems,
            followUpQuestions = followUpQuestions.take(3)
        )
    }
}
