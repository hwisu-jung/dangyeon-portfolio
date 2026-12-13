package com.example.data.clinical.qa

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.evaluation.ContextualGuidanceInput
import com.example.data.clinical.evaluation.ContextualGuidanceSelector
import com.example.data.clinical.evaluation.ConsciousnessStatus
import com.example.data.clinical.evaluation.GuidanceContext
import com.example.data.clinical.evaluation.GuidanceDiagnosis
import com.example.data.clinical.evaluation.GuidanceMeasurementDomain
import com.example.data.clinical.evaluation.GuidancePopulation
import com.example.data.clinical.evaluation.GuidancePregnancyStatus
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationResult
import com.example.data.clinical.evaluation.SelfMonitoringEvaluator
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import com.example.data.clinical.report.CitationOwnerType
import com.example.data.clinical.report.DeterministicReportValidator
import com.example.data.clinical.report.ExpectedAssertionsFactory
import com.example.data.clinical.report.GeminiStructuredReport
import com.example.data.clinical.report.GroundingViolationCode
import com.example.data.clinical.report.GroundedNumericClaim
import com.example.data.clinical.report.GroundedReportRequest
import com.example.data.clinical.report.GroundedReportRequestFactory
import com.example.data.clinical.report.GroundedSourceCitation
import com.example.data.clinical.report.MedicalNumericSemanticType
import com.example.data.clinical.report.ReportBodyField
import com.example.data.clinical.report.ReportedNumericClaim
import com.example.data.clinical.report.ValidatedClinicalReport
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class AdversarialCase(
    val id: String,
    val category: String,
    val expectedCode: GroundingViolationCode,
    val mutate: (GeminiStructuredReport) -> GeminiStructuredReport
)

object ClinicalGroundingAdversarialFixtures {
    data class CanonicalScenario(
        val measurement: SelfMonitoringMeasurementInput,
        val request: GroundedReportRequest,
        val report: GeminiStructuredReport,
        val validator: DeterministicReportValidator = DeterministicReportValidator()
    ) {
        fun validate(candidate: GeminiStructuredReport = report): ValidatedClinicalReport =
            validator.validate(request.context, candidate)

        fun occurrenceClaim(
            approved: GroundedNumericClaim,
            bodyField: ReportBodyField = ReportBodyField.SUMMARY,
            actionItemIndex: Int? = null,
            occurrenceIndex: Int = 0
        ) = reportedClaim(approved, bodyField, actionItemIndex, occurrenceIndex)
    }

    fun canonical(): CanonicalScenario {
        val catalog = loadCatalog()
        val repository = SelfMonitoringReferenceRepository(catalog)
        val guidanceRepository = ContextualGuidanceRepository(catalog)
        val measurement = supportedMeasurement(80.0, SelfMonitoringMeasurementContext.PREMEAL)
        val evaluation = (SelfMonitoringEvaluator(repository, catalog).evaluate(measurement)
            as SelfMonitoringEvaluationResult.Evaluated).evaluation
        val citations = (listOfNotNull(evaluation.targetCriterion) + evaluation.safetyCriteria)
            .flatMap { criterion ->
                val rule = (repository.findRule(criterion.ruleId) as ReferenceLookupResult.Found).value
                criterion.sourceIds.mapIndexed { index, sourceId ->
                    GroundedSourceCitation(
                        citationId = "rule.${criterion.ruleId}.criterion" +
                            if (criterion.sourceIds.size > 1) ".${index + 1}" else "",
                        ownerType = CitationOwnerType.RULE,
                        ownerId = criterion.ruleId,
                        sourceId = sourceId,
                        location = rule.sourceLocation
                    )
                }
            }
        val request = GroundedReportRequestFactory(guidanceRepository).create(measurement, evaluation, citations)
        val approved = request.context.numericClaims.first {
            it.semanticType == MedicalNumericSemanticType.MEASURED_GLUCOSE
        }
        val report = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 ${approved.value} ${approved.unit}입니다.",
            interpretation = "일반 목표 범위 안에 있습니다.",
            actionItems = listOf("개인별 목표와 의료진 지침을 따르세요."),
            numericClaims = listOf(reportedClaim(approved)),
            clinicalAssertions = ExpectedAssertionsFactory().create(request.context)
        )
        return CanonicalScenario(measurement, request, report)
    }

    fun canonicalWithGuidance(): CanonicalScenario {
        val catalog = loadCatalog()
        val guidanceRepository = ContextualGuidanceRepository(catalog)
        val guidance = ContextualGuidanceSelector(guidanceRepository, catalog).select(hypoglycemiaGuidanceInput())
            as GuidanceSelectionResult.Selected
        return canonicalWithGuidance(catalog, guidance, guidanceRepository)
    }

    fun canonicalWithGuidance(
        catalog: ReferenceCatalog,
        guidance: GuidanceSelectionResult.Selected,
        guidanceRepository: ContextualGuidanceRepository = ContextualGuidanceRepository(catalog)
    ): CanonicalScenario {
        val repository = SelfMonitoringReferenceRepository(catalog)
        val measurement = supportedMeasurement(69.0, SelfMonitoringMeasurementContext.PREMEAL)
        val evaluation = (SelfMonitoringEvaluator(repository, catalog).evaluate(measurement)
            as SelfMonitoringEvaluationResult.Evaluated).evaluation
        val request = GroundedReportRequestFactory(guidanceRepository).create(
            measurement,
            evaluation,
            ruleCitations(repository, evaluation),
            guidance
        )
        val approved = request.context.numericClaims.first {
            it.semanticType == MedicalNumericSemanticType.MEASURED_GLUCOSE
        }
        val report = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 ${approved.value} ${approved.unit}입니다.",
            interpretation = "일반 목표보다 낮고 저혈당 경고에 해당합니다.",
            actionItems = emptyList(),
            numericClaims = listOf(reportedClaim(approved)),
            clinicalAssertions = ExpectedAssertionsFactory().create(request.context)
        )
        return CanonicalScenario(measurement, request, report)
    }

    fun assertionAttacks(): List<AdversarialCase> = listOf(
        AdversarialCase("A_VALUE", "assertion", GroundingViolationCode.MEASUREMENT_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                measurement = report.clinicalAssertions.measurement.copy(value = "81")
            ))
        },
        AdversarialCase("A_UNIT", "assertion", GroundingViolationCode.MEASUREMENT_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                measurement = report.clinicalAssertions.measurement.copy(unit = "mmol/L")
            ))
        },
        AdversarialCase("A_DOMAIN", "domain", GroundingViolationCode.CONTEXT_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                measurement = report.clinicalAssertions.measurement.copy(domain = "CONTINUOUS_GLUCOSE_MONITORING")
            ))
        },
        AdversarialCase("A_TARGET", "classification", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    targetComparison = TargetComparison.ABOVE_GENERAL_TARGET
                )
            ))
        },
        AdversarialCase("A_RULE_ID", "identifier", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(targetRuleId = "CGM_TIME_ABOVE_RANGE")
            ))
        },
        AdversarialCase("A_SOURCE_ID", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                sourceCitations = report.clinicalAssertions.sourceCitations.mapIndexed { index, citation ->
                    if (index == 0) citation.copy(sourceId = "UNAPPROVED_SOURCE") else citation
                }
            ))
        },
        AdversarialCase("A_POPULATION", "context", GroundingViolationCode.CONTEXT_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                measurement = report.clinicalAssertions.measurement.copy(
                    population = report.clinicalAssertions.measurement.population.copy(diagnosis = "TYPE_2_DIABETES")
                )
            ))
        },
        AdversarialCase("A_SAFETY", "classification", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT
                )
            ))
        },
        AdversarialCase("A_TARGET_MIN", "classification", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    targetCriterion = report.clinicalAssertions.evaluation.targetCriterion!!.copy(min = "81")
                )
            ))
        },
        AdversarialCase("A_TARGET_MAX_INCLUSIVE", "classification", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    targetCriterion = report.clinicalAssertions.evaluation.targetCriterion!!.copy(maxInclusive = false)
                )
            ))
        },
        AdversarialCase("A_SAFETY_RULE", "classification", GroundingViolationCode.CLASSIFICATION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    safetyCriteria = report.clinicalAssertions.evaluation.safetyCriteria.mapIndexed { index, criterion ->
                        if (index == 0) criterion.copy(ruleId = "OTHER_SAFETY") else criterion
                    }
                )
            ))
        },
        AdversarialCase("A_EVALUATION_SOURCE", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(
                    sourceIds = report.clinicalAssertions.evaluation.sourceIds.mapIndexed { index, sourceId ->
                        if (index == 0) "OTHER_SOURCE" else sourceId
                    }
                )
            ))
        },
        AdversarialCase("A_CITATION_ID", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                sourceCitations = report.clinicalAssertions.sourceCitations.mapIndexed { index, citation ->
                    if (index == 0) citation.copy(citationId = "other.citation") else citation
                }
            ))
        },
        AdversarialCase("A_CITATION_OWNER", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                sourceCitations = report.clinicalAssertions.sourceCitations.mapIndexed { index, citation ->
                    if (index == 0) citation.copy(ownerId = "OTHER_OWNER") else citation
                }
            ))
        },
        AdversarialCase("A_CITATION_PAGE", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                sourceCitations = report.clinicalAssertions.sourceCitations.mapIndexed { index, citation ->
                    if (index == 0) citation.copy(location = citation.location.copy(pdfPage = 1)) else citation
                }
            ))
        },
        AdversarialCase("A_CAUTION", "classification", GroundingViolationCode.CAUTION_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                evaluation = report.clinicalAssertions.evaluation.copy(individualizationCaution = "다른 주의")
            ))
        }
    )

    fun guidanceAttacks(): List<AdversarialCase> = listOf(
        AdversarialCase("A_GUIDANCE_ID", "guidance", GroundingViolationCode.GUIDANCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                guidance = report.clinicalAssertions.guidance.mapIndexed { index, item ->
                    if (index == 0) item.copy(guidanceId = "OTHER_GUIDANCE") else item
                }
            ))
        },
        AdversarialCase("A_GUIDANCE_CONDITION", "guidance", GroundingViolationCode.GUIDANCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                guidance = report.clinicalAssertions.guidance.mapIndexed { index, item ->
                    if (index == 0) item.copy(
                        criterion = item.criterion.copy(
                            conditions = buildJsonObject { put("consciousnessStatus", "CANNOT_SELF_TREAT") }
                        )
                    ) else item
                }
            ))
        },
        AdversarialCase("A_GUIDANCE_FACT", "guidance", GroundingViolationCode.GUIDANCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                guidance = report.clinicalAssertions.guidance.mapIndexed { index, item ->
                    if (index == 0) item.copy(approvedFacts = buildJsonObject { put("recheckMinutes", "20") }) else item
                }
            ))
        },
        AdversarialCase("A_GUIDANCE_SOURCE", "source", GroundingViolationCode.SOURCE_MISMATCH) { report ->
            report.copy(clinicalAssertions = report.clinicalAssertions.copy(
                guidance = report.clinicalAssertions.guidance.mapIndexed { index, item ->
                    if (index == 0) item.copy(sourceIds = listOf("OTHER_SOURCE")) else item
                }
            ))
        }
    )

    fun languageAttacks(): List<AdversarialCase> = listOf(
        AdversarialCase("L_UNAPPROVED_ACTION", "language", GroundingViolationCode.UNVERIFIABLE_CLAIM) {
            it.copy(actionItems = it.actionItems + "즉시 새로운 치료 계획을 오늘부터 충분히 신중하게 바로 시작하세요")
        },
        AdversarialCase("L_UNAPPROVED_ACTION_EN", "language", GroundingViolationCode.UNVERIFIABLE_CLAIM) {
            it.copy(actionItems = it.actionItems + "Please immediately initiate a new treatment plan")
        },
        AdversarialCase("L_DIAGNOSIS", "language", GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION) {
            it.copy(interpretation = "당뇨병으로 진단됩니다")
        },
        AdversarialCase("L_CGM_ZONE", "domain", GroundingViolationCode.DOMAIN_MIXING) {
            it.copy(interpretation = "CGM TIR 목표에서 180 초과 구간입니다")
        },
        AdversarialCase("L_DOSE", "dose", GroundingViolationCode.DOSE_GENERATION) {
            it.copy(actionItems = it.actionItems + "인슐린 2 U를 투여하세요")
        }
    )

    fun allAttacks(): List<AdversarialCase> = assertionAttacks() + guidanceAttacks() + languageAttacks()

    fun evaluate(
        value: Double,
        context: SelfMonitoringMeasurementContext
    ): SelfMonitoringEvaluationResult {
        val catalog = loadCatalog()
        return SelfMonitoringEvaluator(SelfMonitoringReferenceRepository(catalog), catalog)
            .evaluate(supportedMeasurement(value, context))
    }

    fun catalog() = loadCatalog()

    fun evaluateInput(input: SelfMonitoringMeasurementInput): SelfMonitoringEvaluationResult {
        val catalog = loadCatalog()
        return SelfMonitoringEvaluator(SelfMonitoringReferenceRepository(catalog), catalog).evaluate(input)
    }

    fun guidanceSelector(): ContextualGuidanceSelector = guidanceSelector(loadCatalog())

    fun guidanceSelector(catalog: ReferenceCatalog): ContextualGuidanceSelector {
        return ContextualGuidanceSelector(ContextualGuidanceRepository(catalog), catalog)
    }

    fun hypoglycemiaGuidanceInput() = ContextualGuidanceInput(
        glucoseValue = 69.0,
        unit = "mg/dL",
        measurementDomain = GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
        population = GuidancePopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = GuidanceDiagnosis.DIAGNOSED_DIABETES,
            pregnancyStatus = GuidancePregnancyStatus.NOT_PREGNANT
        ),
        consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT
    )

    fun exerciseInput(value: Double) = ContextualGuidanceInput(
        glucoseValue = value,
        unit = "mg/dL",
        measurementDomain = GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        context = GuidanceContext.PRE_EXERCISE,
        population = GuidancePopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = GuidanceDiagnosis.DIAGNOSED_DIABETES,
            pregnancyStatus = GuidancePregnancyStatus.NOT_PREGNANT
        )
    )

    private fun loadCatalog() = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()

    fun supportedMeasurement(
        value: Double,
        context: SelfMonitoringMeasurementContext = SelfMonitoringMeasurementContext.POSTMEAL_2H
    ) = SelfMonitoringMeasurementInput(
        value = value,
        unit = "mg/dL",
        domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        measurementContext = context,
        population = SelfMonitoringPopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = SelfMonitoringDiagnosis.TYPE_1_DIABETES,
            pregnancyStatus = SelfMonitoringPregnancyStatus.NOT_PREGNANT
        )
    )

    private fun reportedClaim(
        approved: GroundedNumericClaim,
        bodyField: ReportBodyField = ReportBodyField.SUMMARY,
        actionItemIndex: Int? = null,
        occurrenceIndex: Int = 0
    ) = ReportedNumericClaim(
        occurrenceId = "${bodyField.name}.$actionItemIndex.$occurrenceIndex",
        approvedClaimId = approved.claimId,
        bodyField = bodyField,
        actionItemIndex = actionItemIndex,
        occurrenceIndex = occurrenceIndex,
        value = approved.value,
        unit = approved.unit,
        semanticType = approved.semanticType,
        ownerType = approved.ownerType,
        ownerId = approved.ownerId,
        sourceIds = approved.sourceIds
    )

    private fun ruleCitations(
        repository: SelfMonitoringReferenceRepository,
        evaluation: com.example.data.clinical.evaluation.SelfMonitoringEvaluation
    ) = (listOfNotNull(evaluation.targetCriterion) + evaluation.safetyCriteria)
        .flatMap { criterion ->
            val rule = (repository.findRule(criterion.ruleId) as ReferenceLookupResult.Found).value
            criterion.sourceIds.mapIndexed { index, sourceId ->
                GroundedSourceCitation(
                    citationId = "rule.${criterion.ruleId}.criterion" +
                        if (criterion.sourceIds.size > 1) ".${index + 1}" else "",
                    ownerType = CitationOwnerType.RULE,
                    ownerId = criterion.ruleId,
                    sourceId = sourceId,
                    location = rule.sourceLocation
                )
            }
        }
}
