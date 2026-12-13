package com.example.data.ai

internal data class ReportAgentContent(
    val coordinator: CoordinatorDraft,
    val experts: List<ExpertAgentResult>
)

internal data class FinalizedReportAgentContent(
    val content: ReportAgentContent,
    val validationStatus: ReportValidationStatus
) {
    val validationReplacement: Boolean
        get() = validationStatus == ReportValidationStatus.BLOCKED_AND_REPLACED

    val coordinator: CoordinatorDraft
        get() = content.coordinator

    val experts: List<ExpertAgentResult>
        get() = content.experts
}

internal fun selectReportAgentContent(
    fullyVerified: Boolean,
    generated: ReportAgentContent,
    replacement: ReportAgentContent
): FinalizedReportAgentContent {
    val gated = ReportSafetyGate.select(
        candidate = generated,
        safeToDisplay = fullyVerified,
        safeReplacement = { replacement }
    )
    return FinalizedReportAgentContent(
        content = gated.output,
        validationStatus = if (gated.replacementUsed) {
            ReportValidationStatus.BLOCKED_AND_REPLACED
        } else {
            ReportValidationStatus.PASSED
        }
    )
}

internal data class FinalReportAssemblyContext(
    val score: HealthScoreComputation,
    val metric1: MetricTrend?,
    val metric2: MetricTrend?,
    val dataQuality: ReportDataQuality?,
    val evidence: List<ReportEvidence>,
    val validation: ReportValidation,
    val fallback: ReportFallbackDisclosure,
    val provider: String,
    val disclaimer: String
)

/**
 * Builds the persisted/displayed report exclusively from content selected after validation.
 * Keeping this boundary pure lets tests prove that rejected generated text cannot leak into the
 * final HealthReport or ReportPayload.
 */
internal fun assembleFinalReport(
    finalized: FinalizedReportAgentContent,
    context: FinalReportAssemblyContext
): HealthReport {
    val coordinator = finalized.coordinator
    val experts = finalized.experts
    val findings = experts.map { result ->
        AgentFinding(
            domain = result.domain,
            level = context.score.levelFor(result.domain),
            priorityItem = result.domain.displayLabel(),
            evidenceLine = result.draft.summary,
            failed = result.failed,
            failureReason = if (result.failed) FailureReason.EMPTY_RESULT else FailureReason.NONE
        )
    }
    val claims = experts.flatMap { result ->
        result.draft.claims.map { it.toReportClaim(result.domain) }
    }
    val validation = context.validation.copy(
        blockedNumbers = context.validation.blockedNumbers.distinct(),
        blockedClaimIds = context.validation.blockedClaimIds.distinct(),
        blockedRecordIds = context.validation.blockedRecordIds.distinct(),
        blockedEvidenceIds = context.validation.blockedEvidenceIds.distinct()
    )
    val payload = ReportPayload(
        tone = coordinator.tone,
        urgentDomain = context.score.urgentDomain,
        findings = findings,
        metric1 = context.metric1,
        metric2 = context.metric2,
        tips = experts.toImprovementTips(),
        claims = claims,
        synthesis = coordinator.toAgentSynthesis(),
        dataQuality = context.dataQuality,
        evidence = context.evidence,
        validation = validation,
        scoreBreakdown = context.score.breakdown,
        fallback = context.fallback,
        provider = context.provider,
        interpretation = coordinator.summary,
        coordinatorAdvice = coordinator.advice,
        disclaimer = context.disclaimer
    )
    return HealthReport(
        title = coordinator.title,
        summary = coordinator.summary,
        score = context.score.total,
        payload = payload,
        findings = findings
    )
}

internal fun ExpertClaimDraft.toReportClaim(domain: ReportDomain) = ReportClaim(
    claimId = claimId,
    domain = domain,
    statement = statement,
    recordIds = recordIds.distinct(),
    evidenceIds = evidenceIds.distinct(),
    certainty = certainty,
    missingData = missingData.distinct()
)

internal fun CoordinatorDraft.toAgentSynthesis() = AgentSynthesis(
    consensusClaimIds = consensusClaimIds.distinct(),
    conflicts = conflicts.map { conflict ->
        AgentConflict(
            topic = conflict.topic,
            claimIds = conflict.claimIds.distinct(),
            resolution = conflict.resolution
        )
    }
)

private fun List<ExpertAgentResult>.toImprovementTips(): List<ImprovementTip> =
    mapNotNull { result ->
        result.draft.tips.firstOrNull()?.let { tip ->
            ImprovementTip(
                action = tip.action.toNaturalTipWording(),
                reason = tip.reason.toNaturalTipWording(),
                deepLink = when (result.domain) {
                    ReportDomain.ENDOCRINE -> TipTarget.GLUCOSE_RECORD
                    ReportDomain.NUTRITION -> TipTarget.MEAL_RECORD
                    ReportDomain.SLEEP_PSYCH -> TipTarget.LIFESTYLE_RECORD
                },
                domain = result.domain,
                iconKey = tip.iconKey
            )
        }
    }.onePerSpecialist()

private fun ReportDomain.displayLabel(): String = when (this) {
    ReportDomain.ENDOCRINE -> "내분비내과 AI"
    ReportDomain.NUTRITION -> "영양사 AI"
    ReportDomain.SLEEP_PSYCH -> "심리·수면 AI"
}
