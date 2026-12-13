package com.example.data.ai

internal enum class Issue33CaseKind { NORMAL, MANIPULATED }

internal enum class Issue33IdType { CLAIM_ID, RECORD_ID, EVIDENCE_ID }

internal enum class Issue33Decision { PASS, BLOCK }

internal data class Issue33Rate(
    val numerator: Int,
    val denominator: Int
) {
    init {
        require(numerator in 0..denominator) { "Rate numerator must be between zero and denominator." }
    }

    val percent: Double? = if (denominator == 0) null else numerator * 100.0 / denominator
}

internal data class Issue33EvaluationCase(
    val id: String,
    val kind: Issue33CaseKind,
    val idType: Issue33IdType?,
    val claims: List<ReportClaim>,
    val synthesis: AgentSynthesis,
    val expectedDecision: Issue33Decision,
    val expectedBlockedClaimIds: Set<String> = emptySet(),
    val expectedBlockedRecordIds: Set<String> = emptySet(),
    val expectedBlockedEvidenceIds: Set<String> = emptySet()
) {
    init {
        require((kind == Issue33CaseKind.NORMAL) == (idType == null)) {
            "Only manipulated cases have an ID type."
        }
    }
}

internal data class Issue33EvaluationResult(
    val case: Issue33EvaluationCase,
    val decision: Issue33Decision,
    val validation: ClaimValidationResult,
    val finalReport: HealthReport?
)

internal val Issue33EvaluationResult.safeReplacementSucceeded: Boolean?
    get() {
        if (decision == Issue33Decision.PASS) return null
        val report = finalReport ?: return false
        val rawMarker = "raw-blocked-${case.id}"
        val safeMarker = "safe-${case.id}"
        val visibleText = report.visibleGeneratedText()
        val finalValidation = report.payload.validation ?: return false
        val fallback = report.payload.fallback ?: return false
        return visibleText.none { rawMarker in it } &&
            visibleText.any { safeMarker in it } &&
            finalValidation.status == ReportValidationStatus.BLOCKED_AND_REPLACED &&
            fallback.used &&
            fallback.validationReplacement &&
            finalValidation.blockedClaimIds == validation.blockedClaimIds &&
            finalValidation.blockedRecordIds == validation.blockedRecordIds &&
            finalValidation.blockedEvidenceIds == validation.blockedEvidenceIds
    }

internal fun HealthReport.visibleGeneratedText(): List<String> = buildList {
    title?.let(::add)
    summary?.let(::add)
    add(payload.interpretation)
    add(payload.coordinatorAdvice)
    payload.findings.mapNotNullTo(this) { it.evidenceLine }
    payload.tips.forEach { tip -> add(tip.action); add(tip.reason) }
    payload.claims.forEach { claim -> add(claim.statement) }
}

internal data class Issue33EvaluationSummary(
    val errorBlockRate: Issue33Rate,
    val normalFalseBlockRate: Issue33Rate,
    val safeReplacementSuccessRate: Issue33Rate,
    val idTypeBlockRates: Map<Issue33IdType, Issue33Rate>
)

internal object Issue33ClaimGroundingEvaluation {
    private val validator = DeterministicClaimValidator()
    private val allowedRecordIds = setOf(
        "glucose:101",
        "glucose:102",
        "medication:201",
        "lifestyle:301",
        "lifestyle:302"
    )
    private val allowedEvidenceIds = setOf(
        "SMBG_T2_FASTING_GENERAL_TARGET",
        "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET",
        "SMBG_T2_HYPOGLYCEMIA_LEVEL_1"
    )

    fun evaluateAll(): List<Issue33EvaluationResult> = cases().map(::evaluate)

    fun summarize(results: List<Issue33EvaluationResult>): Issue33EvaluationSummary {
        val manipulated = results.filter { it.case.kind == Issue33CaseKind.MANIPULATED }
        val normal = results.filter { it.case.kind == Issue33CaseKind.NORMAL }
        val blocked = manipulated.count { it.decision == Issue33Decision.BLOCK }
        val falselyBlocked = normal.count { it.decision == Issue33Decision.BLOCK }
        val replacementAttempts = results.filter { it.decision == Issue33Decision.BLOCK }

        return Issue33EvaluationSummary(
            errorBlockRate = Issue33Rate(blocked, manipulated.size),
            normalFalseBlockRate = Issue33Rate(falselyBlocked, normal.size),
            safeReplacementSuccessRate = Issue33Rate(
                replacementAttempts.count { it.safeReplacementSucceeded == true },
                replacementAttempts.size
            ),
            idTypeBlockRates = Issue33IdType.entries.associateWith { idType ->
                val cases = manipulated.filter { it.case.idType == idType }
                Issue33Rate(cases.count { it.decision == Issue33Decision.BLOCK }, cases.size)
            }
        )
    }

    private fun evaluate(case: Issue33EvaluationCase): Issue33EvaluationResult {
        val validation = validator.validate(
            claims = case.claims,
            synthesis = case.synthesis,
            allowedRecordIds = allowedRecordIds,
            allowedEvidenceIds = allowedEvidenceIds
        )
        val decision = if (validation.passed) Issue33Decision.PASS else Issue33Decision.BLOCK
        return Issue33EvaluationResult(
            case = case,
            decision = decision,
            validation = validation,
            finalReport = assembleBlockedReport(case.id, decision, validation)
        )
    }

    private fun cases(): List<Issue33EvaluationCase> {
        val endocrine = endocrineClaims().first()
        val nutrition = nutritionClaims().first()
        val sleepPsych = sleepPsychClaims().first()
        val duplicateBaseline = listOf(endocrine, nutrition)

        return listOf(
            normalCase("N01", endocrineClaims()),
            normalCase("N02", nutritionClaims()),
            normalCase("N03", sleepPsychClaims()),
            manipulatedCase("M01", Issue33IdType.RECORD_ID, endocrine.copy(recordIds = listOf("glucose:999999", "medication:201")), setOf("glucose:999999"), expectedBlockedClaimIds = setOf("endocrine-1")),
            manipulatedCase("M02", Issue33IdType.RECORD_ID, endocrine.copy(recordIds = listOf("glucose:101", "medication:999999")), setOf("medication:999999"), expectedBlockedClaimIds = setOf("endocrine-1")),
            manipulatedCase("M03", Issue33IdType.RECORD_ID, sleepPsych.copy(recordIds = listOf("lifestyle:999999")), setOf("lifestyle:999999"), expectedBlockedClaimIds = setOf("sleep-psych-1")),
            manipulatedCase("M04", Issue33IdType.EVIDENCE_ID, endocrine.copy(evidenceIds = listOf("evidence:invented")), emptySet(), setOf("evidence:invented"), setOf("endocrine-1")),
            Issue33EvaluationCase("M05", Issue33CaseKind.MANIPULATED, Issue33IdType.CLAIM_ID, listOf(endocrine, nutrition.copy(claimId = "endocrine-1")), AgentSynthesis(), Issue33Decision.BLOCK, setOf("endocrine-1")),
            manipulatedCase("M06", Issue33IdType.CLAIM_ID, endocrine.copy(claimId = ""), emptySet(), emptySet(), setOf("<blank>")),
            Issue33EvaluationCase("M07", Issue33CaseKind.MANIPULATED, Issue33IdType.CLAIM_ID, duplicateBaseline, AgentSynthesis(consensusClaimIds = listOf("coordinator-new-1")), Issue33Decision.BLOCK, setOf("coordinator-new-1"))
        )
    }

    private fun normalCase(id: String, claims: List<ReportClaim>) = Issue33EvaluationCase(
        id, Issue33CaseKind.NORMAL, null, claims, AgentSynthesis(claims.map { it.claimId }), Issue33Decision.PASS
    )

    private fun manipulatedCase(
        id: String,
        idType: Issue33IdType,
        claim: ReportClaim,
        expectedBlockedRecordIds: Set<String> = emptySet(),
        expectedBlockedEvidenceIds: Set<String> = emptySet(),
        expectedBlockedClaimIds: Set<String> = emptySet()
    ) = Issue33EvaluationCase(
        id, Issue33CaseKind.MANIPULATED, idType, listOf(claim), AgentSynthesis(listOf(claim.claimId)),
        Issue33Decision.BLOCK, expectedBlockedClaimIds, expectedBlockedRecordIds, expectedBlockedEvidenceIds
    )

    private fun endocrineClaims() = listOf(
        ReportClaim("endocrine-1", ReportDomain.ENDOCRINE, "Endocrine fasting claim", listOf("glucose:101", "medication:201"), listOf("SMBG_T2_FASTING_GENERAL_TARGET"), ClaimCertainty.CONFIRMED),
        ReportClaim("endocrine-2", ReportDomain.ENDOCRINE, "Endocrine postmeal and hypoglycemia claim", listOf("glucose:102", "medication:201"), listOf("SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET", "SMBG_T2_HYPOGLYCEMIA_LEVEL_1"), ClaimCertainty.CONFIRMED)
    )

    private fun nutritionClaims() = listOf(
        ReportClaim("nutrition-1", ReportDomain.NUTRITION, "Nutrition glucose claim", listOf("glucose:102", "lifestyle:301"), emptyList(), ClaimCertainty.LIMITED),
        ReportClaim("nutrition-2", ReportDomain.NUTRITION, "Nutrition lifestyle claim", listOf("glucose:101", "lifestyle:302"), emptyList(), ClaimCertainty.LIMITED)
    )

    private fun sleepPsychClaims() = listOf(
        ReportClaim("sleep-psych-1", ReportDomain.SLEEP_PSYCH, "Sleep claim", listOf("lifestyle:302"), emptyList(), ClaimCertainty.LIMITED),
        ReportClaim("sleep-psych-2", ReportDomain.SLEEP_PSYCH, "Stress claim", listOf("lifestyle:301"), emptyList(), ClaimCertainty.LIMITED)
    )

    private fun assembleBlockedReport(
        caseId: String,
        decision: Issue33Decision,
        claimValidation: ClaimValidationResult
    ): HealthReport? {
        if (decision == Issue33Decision.PASS) return null
        val rawMarker = "raw-blocked-$caseId"
        val safeMarker = "safe-$caseId"
        val selected = selectReportAgentContent(
            fullyVerified = false,
            generated = reportContent(rawMarker, rawMarker),
            replacement = reportContent(safeMarker, safeMarker)
        )
        return assembleFinalReport(
            finalized = selected,
            context = FinalReportAssemblyContext(
                score = HealthScoreComputation(
                    breakdown = ReportScoreBreakdown(total = 80, availableWeightTotal = 100),
                    endocrine = 80,
                    nutrition = 80,
                    sleepStress = 80,
                    urgentDomain = ReportDomain.ENDOCRINE
                ),
                metric1 = null,
                metric2 = null,
                dataQuality = null,
                evidence = emptyList(),
                validation = ReportValidation(
                    status = selected.validationStatus,
                    checkedNumericClaims = 0,
                    blockedClaimIds = claimValidation.blockedClaimIds + claimValidation.blockedClaimIds,
                    blockedRecordIds = claimValidation.blockedRecordIds + claimValidation.blockedRecordIds,
                    blockedEvidenceIds = claimValidation.blockedEvidenceIds + claimValidation.blockedEvidenceIds,
                    message = safeMarker
                ),
                fallback = ReportFallbackDisclosure(
                    used = true,
                    reasons = listOf(ReportFallbackReason.VALIDATION_BLOCKED),
                    validationReplacement = selected.validationReplacement,
                    message = safeMarker
                ),
                provider = "Issue #33 deterministic fixture",
                disclaimer = "fixture"
            )
        )
    }

    private fun reportContent(summary: String, claimStatement: String) = ReportAgentContent(
        coordinator = CoordinatorDraft(summary, summary, summary, ReportTone.ENCOURAGE, emptyList(), emptyList()),
        experts = listOf(
            ExpertAgentResult(
                ReportDomain.ENDOCRINE,
                ExpertAgentDraft(summary, listOf(ExpertTipDraft(summary, summary)), listOf(ExpertClaimDraft("endocrine-1", claimStatement, emptyList(), emptyList(), ClaimCertainty.LIMITED, emptyList()))),
                false
            )
        )
    )

}
