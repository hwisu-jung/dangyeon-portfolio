package com.example.data.clinical

import com.example.data.clinical.evaluation.ContextualGuidanceInput
import com.example.data.clinical.evaluation.ContextualGuidanceSelector
import com.example.data.clinical.evaluation.GuidanceDiagnosis
import com.example.data.clinical.evaluation.GuidanceSelectionErrorCode
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringEvaluation
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationErrorCode
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationResult
import com.example.data.clinical.evaluation.SelfMonitoringEvaluator
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceLookupFailureCode
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import com.example.data.clinical.report.CitationOwnerType
import com.example.data.clinical.report.ClinicalGroundingResult
import com.example.data.clinical.report.DeterministicReportValidator
import com.example.data.clinical.report.GeminiStructuredReport
import com.example.data.clinical.report.GroundedClinicalContext
import com.example.data.clinical.report.GroundedReportRequestAssemblyException
import com.example.data.clinical.report.GroundedReportRequestFactory
import com.example.data.clinical.report.GroundedSourceCitation
import com.example.data.clinical.report.GroundingReasonCode
import com.example.data.clinical.report.ValidatedClinicalReport

class DefaultClinicalGroundingFacade(
    catalog: ReferenceCatalog
) : ClinicalGroundingFacade {
    private val selfMonitoringRepository = SelfMonitoringReferenceRepository(catalog)
    private val guidanceRepository = ContextualGuidanceRepository(catalog)
    private val evaluator = SelfMonitoringEvaluator(selfMonitoringRepository, catalog)
    private val selector = ContextualGuidanceSelector(guidanceRepository, catalog)
    private val requestFactory = GroundedReportRequestFactory(guidanceRepository)
    private val validator = DeterministicReportValidator()

    override fun evaluate(input: ClinicalGroundingInput): ClinicalGroundingResult {
        input.guidance?.takeUnless { agrees(input.measurement, it) }?.let {
            return ClinicalGroundingResult.Unsupported(GroundingReasonCode.INVALID_INPUT)
        }
        val evaluation = when (val result = evaluator.evaluate(input.measurement)) {
            is SelfMonitoringEvaluationResult.Evaluated -> result.evaluation
            is SelfMonitoringEvaluationResult.Rejected ->
                return ClinicalGroundingResult.Unsupported(result.code.toGroundingReason())
        }
        val selected = when (val guidance = input.guidance?.let(selector::select)) {
            null -> null
            is GuidanceSelectionResult.Selected -> guidance
            is GuidanceSelectionResult.InputRequired -> {
                if (guidance.missingInputs.isEmpty()) {
                    return ClinicalGroundingResult.Unsupported(GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE)
                }
                return ClinicalGroundingResult.InputRequired(
                    guidance.missingInputs,
                    GroundingReasonCode.MISSING_REQUIRED_INPUT
                )
            }
            is GuidanceSelectionResult.Unsupported ->
                return ClinicalGroundingResult.Unsupported(guidance.code.toGroundingReason())
        }
        return try {
            val request = requestFactory.create(
                input.measurement,
                evaluation,
                resolveRuleCitations(evaluation),
                selected
            )
            ClinicalGroundingResult.Ready(request.context, request)
        } catch (error: GroundedReportRequestAssemblyException) {
            ClinicalGroundingResult.Unsupported(error.reasonCode)
        }
    }

    override fun validateReport(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport
    ): ValidatedClinicalReport = validator.validate(context, report)

    private fun agrees(
        measurement: SelfMonitoringMeasurementInput,
        guidance: ContextualGuidanceInput
    ): Boolean =
        (guidance.glucoseValue == null || guidance.glucoseValue == measurement.value) &&
            guidance.unit == measurement.unit &&
            guidance.measurementDomain.name == measurement.domain.name &&
            guidance.population.ageGroup == measurement.population.ageGroup &&
            guidance.population.diagnosis == GuidanceDiagnosis.DIAGNOSED_DIABETES &&
            measurement.population.diagnosis in setOf(
                SelfMonitoringDiagnosis.TYPE_1_DIABETES,
                SelfMonitoringDiagnosis.TYPE_2_DIABETES
            ) &&
            guidance.population.pregnancyStatus.name == measurement.population.pregnancyStatus.name

    private fun resolveRuleCitations(
        evaluation: SelfMonitoringEvaluation
    ): List<GroundedSourceCitation> =
        (listOfNotNull(evaluation.targetCriterion) + evaluation.safetyCriteria).flatMap { criterion ->
            val rule = when (val lookup = selfMonitoringRepository.findRule(criterion.ruleId)) {
                is ReferenceLookupResult.Found -> lookup.value
                is ReferenceLookupResult.NotFound -> throw citationFailure(
                    criterion.ruleId,
                    GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
                    "Applied evaluation criterion is absent from the active rule repository."
                )
                is ReferenceLookupResult.DomainFailure -> throw citationFailure(
                    criterion.ruleId,
                    if (lookup.code == ReferenceLookupFailureCode.INACTIVE_DATASET_ACCESS) {
                        GroundingReasonCode.INACTIVE_DATASET_ACCESS
                    } else {
                        GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE
                    },
                    "Applied evaluation criterion does not belong to the active rule repository."
                )
            }
            if (rule.sourceIds != criterion.sourceIds) {
                throw citationFailure(
                    criterion.ruleId,
                    GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
                    "Applied evaluation criterion sources differ from the active rule repository."
                )
            }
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

    private fun citationFailure(
        ruleId: String,
        reasonCode: GroundingReasonCode,
        message: String
    ) = GroundedReportRequestAssemblyException(
        reasonCode,
        "evaluation.criteria[$ruleId]",
        message
    )
}

private fun SelfMonitoringEvaluationErrorCode.toGroundingReason(): GroundingReasonCode = when (this) {
    SelfMonitoringEvaluationErrorCode.INVALID_INPUT -> GroundingReasonCode.INVALID_INPUT
    SelfMonitoringEvaluationErrorCode.UNIT_MISMATCH -> GroundingReasonCode.UNIT_MISMATCH
    SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN -> GroundingReasonCode.UNSUPPORTED_MEASUREMENT_DOMAIN
    SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT -> GroundingReasonCode.UNSUPPORTED_MEASUREMENT_CONTEXT
    SelfMonitoringEvaluationErrorCode.UNSUPPORTED_POPULATION -> GroundingReasonCode.UNSUPPORTED_POPULATION
    SelfMonitoringEvaluationErrorCode.NO_MATCHING_RULE -> GroundingReasonCode.NO_MATCHING_RULE
    SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE -> GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE
}

private fun GuidanceSelectionErrorCode.toGroundingReason(): GroundingReasonCode = when (this) {
    GuidanceSelectionErrorCode.INVALID_INPUT -> GroundingReasonCode.INVALID_INPUT
    GuidanceSelectionErrorCode.UNIT_MISMATCH -> GroundingReasonCode.UNIT_MISMATCH
    GuidanceSelectionErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN -> GroundingReasonCode.UNSUPPORTED_MEASUREMENT_DOMAIN
    GuidanceSelectionErrorCode.UNSUPPORTED_POPULATION -> GroundingReasonCode.UNSUPPORTED_POPULATION
    GuidanceSelectionErrorCode.UNSUPPORTED_CONTEXT -> GroundingReasonCode.UNSUPPORTED_CONTEXT
    GuidanceSelectionErrorCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED -> GroundingReasonCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED
    GuidanceSelectionErrorCode.NO_MATCHING_GUIDANCE -> GroundingReasonCode.NO_MATCHING_GUIDANCE
    GuidanceSelectionErrorCode.REFERENCE_INTEGRITY_FAILURE -> GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE
}
