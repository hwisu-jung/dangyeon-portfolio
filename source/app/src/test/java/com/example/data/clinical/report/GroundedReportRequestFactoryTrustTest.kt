package com.example.data.clinical.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.evaluation.ContextualGuidanceInput
import com.example.data.clinical.evaluation.ContextualGuidanceSelector
import com.example.data.clinical.evaluation.GuidanceContext
import com.example.data.clinical.evaluation.GuidanceDiagnosis
import com.example.data.clinical.evaluation.GuidanceMeasurementDomain
import com.example.data.clinical.evaluation.GuidancePopulation
import com.example.data.clinical.evaluation.GuidancePregnancyStatus
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.RecoveryStatus
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationResult
import com.example.data.clinical.evaluation.SelfMonitoringEvaluator
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GroundedReportRequestFactoryTrustTest {
    private val catalog = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()
    private val guidanceRepository = ContextualGuidanceRepository(catalog)
    private val guidanceSelector = ContextualGuidanceSelector(guidanceRepository, catalog)
    private val ruleRepository = SelfMonitoringReferenceRepository(catalog)
    private val factory = GroundedReportRequestFactory(guidanceRepository)
    private val measurement = testMeasurement(69.0, SelfMonitoringMeasurementContext.PREMEAL)
    private val evaluation = (SelfMonitoringEvaluator(ruleRepository, catalog).evaluate(measurement)
        as SelfMonitoringEvaluationResult.Evaluated).evaluation
    private val ruleCitations = (listOfNotNull(evaluation.targetCriterion) + evaluation.safetyCriteria)
        .flatMap { criterion ->
            val rule = (ruleRepository.findRule(criterion.ruleId) as ReferenceLookupResult.Found).value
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
    private val selected = guidanceSelector.select(hypoglycemiaInput()) as GuidanceSelectionResult.Selected
    private val multiSelected = guidanceSelector.select(
        hypoglycemiaInput().copy(
            insulinOrSecretagogueUse = true,
            recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED,
            insulinUse = true,
            highHypoglycemiaRisk = true
        )
    ) as GuidanceSelectionResult.Selected

    @Test
    fun repositorySelectedGuidanceBuildsARequest() {
        val request = factory.create(measurement, evaluation, ruleCitations, selected)

        assertEquals(selected.guidanceIds, request.context.guidance.map { it.guidanceId })
    }

    @Test
    fun repositoryCitationsBuildANoGuidanceRequest() {
        val request = factory.create(measurement, evaluation, ruleCitations)

        assertEquals(emptyList<GroundedAppliedGuidance>(), request.context.guidance)
    }

    @Test
    fun rejectsMeasurementUnitMismatchWithTypedUnitFailure() {
        // Catches replacement of the factory's unit boundary with an untyped or wrong-field failure.
        assertFactoryFailure(
            measurement = measurement.copy(unit = "mmol/L"),
            expectedReasonCode = GroundingReasonCode.UNIT_MISMATCH,
            expectedField = "measurement.unit"
        )
    }

    @Test
    fun rejectsNonRuleCitationOwnerWithTypedIntegrityFailure() {
        // Catches removal of the citation-owner boundary before citation ordering is checked.
        assertFactoryFailure(
            citations = ruleCitations.mapIndexed { index, citation ->
                if (index == 0) citation.copy(ownerType = CitationOwnerType.GUIDANCE) else citation
            },
            expectedReasonCode = GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
            expectedField = "ruleCitations.ownerType"
        )
    }

    @Test
    fun rejectsCitationOwnerSourceOrderMismatchWithTypedIntegrityFailure() {
        // Catches removal of the target/safety owner-source ordering boundary.
        assertFactoryFailure(
            citations = ruleCitations.reversed(),
            expectedReasonCode = GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
            expectedField = "ruleCitations"
        )
    }

    @Test
    fun rejectsDuplicateRuleCitationIdWithTypedIntegrityFailure() {
        // Catches removal of the rule-citation ID uniqueness boundary after valid owner/source ordering.
        assertFactoryFailure(
            citations = ruleCitations.mapIndexed { index, citation ->
                if (index == 1) citation.copy(citationId = ruleCitations.first().citationId) else citation
            },
            expectedReasonCode = GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
            expectedField = "ruleCitations.citationId"
        )
    }

    @Test
    fun rejectsCitationSourceFirstUseMismatchWithTypedIntegrityFailure() {
        // Catches removal of the final generated-citation first-use source validation.
        assertFactoryFailure(
            evaluation = evaluation.copy(sourceIds = evaluation.sourceIds + "UNAPPROVED_SOURCE"),
            expectedReasonCode = GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
            expectedField = "sourceCitations.sourceId"
        )
    }

    @Test
    fun rejectsSelectedGuidanceWhoseOuterIdsOrSourcesDifferFromRepository() {
        // Catches removed repository resolution, uniqueness validation, or source first-use validation.
        listOf(
            Triple("unknown guidance ID: repository resolution validation", selected.copy(guidanceIds = listOf("UNKNOWN_GUIDANCE")), "guidance.guidanceIds[0]"),
            Triple("empty guidance IDs: non-empty uniqueness validation", selected.copy(guidanceIds = emptyList()), "guidance.guidanceIds"),
            Triple(
                "duplicate guidance ID: uniqueness validation",
                selected.copy(guidanceIds = selected.guidanceIds + selected.guidanceIds.first()),
                "guidance.guidanceIds"
            ),
            Triple(
                "extra resolved guidance ID: applied evidence equality validation",
                selected.copy(guidanceIds = selected.guidanceIds + "EXERCISE_BELOW_90_CARBOHYDRATE"),
                "guidance.appliedGuidance"
            ),
            Triple(
                "reordered guidance IDs: applied evidence order validation",
                multiSelected.copy(guidanceIds = multiSelected.guidanceIds.reversed()),
                "guidance.appliedGuidance"
            ),
            Triple("empty source IDs: source equality validation", selected.copy(sourceIds = emptyList()), "guidance.sourceIds"),
            Triple(
                "extra source ID: source equality validation",
                selected.copy(sourceIds = selected.sourceIds + "UNAPPROVED_SOURCE"),
                "guidance.sourceIds"
            ),
            Triple(
                "altered source IDs: source equality validation",
                selected.copy(sourceIds = selected.sourceIds.map { "ALTERED_$it" }),
                "guidance.sourceIds"
            )
        ).forEach { (case, mutated, field) ->
            assertIntegrityFailure(mutated, field, case)
        }
    }

    @Test
    fun rejectsSelectedGuidanceWhoseAppliedListDiffersFromRepository() {
        // Catches omitted exact applied evidence and applied ordering validation.
        listOf(
            "missing applied guidance: applied evidence equality validation" to multiSelected.copy(appliedGuidance = multiSelected.appliedGuidance.drop(1)),
            "duplicate applied guidance: applied evidence equality validation" to multiSelected.copy(
                appliedGuidance = multiSelected.appliedGuidance + multiSelected.appliedGuidance.first()
            ),
            "reordered applied guidance: applied evidence order validation" to multiSelected.copy(appliedGuidance = multiSelected.appliedGuidance.reversed())
        ).forEach { (case, mutated) ->
            assertIntegrityFailure(mutated, "guidance.appliedGuidance", case)
        }
    }

    @Test
    fun rejectsSelectedGuidanceWhoseAppliedEvidenceFieldsDifferFromRepository() {
        // Catches a partial evidence comparison that omits one externally serializable applied field.
        val item = selected.appliedGuidance.first()
        val threshold = requireNotNull(item.criterion.glucoseThreshold)
        listOf(
            "applied ID: exact applied evidence equality validation" to item.copy(guidanceId = "UNKNOWN_GUIDANCE"),
            "approved facts: exact applied evidence equality validation" to item.copy(approvedFacts = buildJsonObject { put("recheckMinutes", 20) }),
            "conditions: exact applied evidence equality validation" to item.copy(criterion = item.criterion.copy(conditions = buildJsonObject {
                put("consciousnessStatus", "CANNOT_SELF_TREAT")
            })),
            "threshold minimum: exact applied evidence equality validation" to item.copy(criterion = item.criterion.copy(glucoseThreshold = threshold.copy(min = 1.0))),
            "threshold minimum inclusivity: exact applied evidence equality validation" to item.copy(
                criterion = item.criterion.copy(glucoseThreshold = threshold.copy(minInclusive = !threshold.minInclusive))
            ),
            "threshold maximum: exact applied evidence equality validation" to item.copy(criterion = item.criterion.copy(glucoseThreshold = threshold.copy(max = 71.0))),
            "threshold maximum inclusivity: exact applied evidence equality validation" to item.copy(
                criterion = item.criterion.copy(glucoseThreshold = threshold.copy(maxInclusive = !threshold.maxInclusive))
            ),
            "applied source IDs empty: exact applied evidence equality validation" to item.copy(sourceIds = emptyList()),
            "applied source IDs extra: exact applied evidence equality validation" to item.copy(sourceIds = item.sourceIds + "UNAPPROVED_SOURCE"),
            "source location: exact applied evidence equality validation" to item.copy(sourceLocation = item.sourceLocation.copy(pdfPage = item.sourceLocation.pdfPage + 1))
        ).forEach { (case, mutatedItem) ->
            assertIntegrityFailure(
                selected.copy(appliedGuidance = listOf(mutatedItem)),
                "guidance.appliedGuidance",
                case
            )
        }
    }

    private fun assertIntegrityFailure(
        mutated: GuidanceSelectionResult.Selected,
        field: String,
        case: String
    ) {
        val error = assertThrows(GroundedReportRequestAssemblyException::class.java) {
            factory.create(measurement, evaluation, ruleCitations, mutated)
        }
        assertEquals(case, GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE, error.reasonCode)
        assertEquals(case, field, error.field)
    }

    private fun assertFactoryFailure(
        measurement: SelfMonitoringMeasurementInput = this.measurement,
        evaluation: com.example.data.clinical.evaluation.SelfMonitoringEvaluation = this.evaluation,
        citations: List<GroundedSourceCitation> = ruleCitations,
        expectedReasonCode: GroundingReasonCode,
        expectedField: String
    ) {
        val error = assertThrows(GroundedReportRequestAssemblyException::class.java) {
            factory.create(measurement, evaluation, citations)
        }
        assertEquals(expectedReasonCode, error.reasonCode)
        assertEquals(expectedField, error.field)
    }

    private fun hypoglycemiaInput() = ContextualGuidanceInput(
        glucoseValue = 69.0,
        unit = "mg/dL",
        measurementDomain = GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
        population = GuidancePopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = GuidanceDiagnosis.DIAGNOSED_DIABETES,
            pregnancyStatus = GuidancePregnancyStatus.NOT_PREGNANT
        ),
        consciousnessStatus = com.example.data.clinical.evaluation.ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT
    )

    private fun testMeasurement(value: Double, context: SelfMonitoringMeasurementContext) =
        SelfMonitoringMeasurementInput(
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
}
