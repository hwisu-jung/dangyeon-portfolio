package com.example.data.clinical

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.evaluation.GuidanceMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.qa.ClinicalGroundingAdversarialFixtures
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.common.SourceLocation
import com.example.data.clinical.report.CitationOwnerType
import com.example.data.clinical.report.ClinicalGroundingResult
import com.example.data.clinical.report.GeminiStructuredReport
import com.example.data.clinical.report.GroundedSourceCitation
import com.example.data.clinical.report.GroundingReasonCode
import com.example.data.clinical.report.GroundingViolationCode
import com.example.data.clinical.report.ExpectedAssertionsFactory
import com.example.data.clinical.report.ReportBodyField
import com.example.data.clinical.report.ReportedNumericClaim
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClinicalGroundingFacadeIntegrationTest {
    private val strictJson = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
    }
    private val catalog = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()
    private val facade = DefaultClinicalGroundingFacade(catalog)

    @Test
    fun normalRawFixturePassesThroughTheFacadeGate() {
        val ready = readyForEightyPremeal()
        val report = strictJson.decodeFromString<GeminiStructuredReport>(fixture("adversarial-ready.json"))

        val validated = facade.validateReport(ready.context, report)

        assertTrue(validated.safeToDisplay)
        assertSame(report, validated.report)
        assertTrue(validated.violations.isEmpty())
    }

    @Test
    fun tamperedRawFixtureIsFullyBlockedByTheFacadeGate() {
        val ready = readyForEightyPremeal()
        val report = strictJson.decodeFromString<GeminiStructuredReport>(fixture("adversarial-partial-tamper.json"))

        val validated = facade.validateReport(ready.context, report)

        assertFalse(validated.safeToDisplay)
        assertNull(validated.report)
        assertEquals(
            listOf(GroundingViolationCode.CLASSIFICATION_MISMATCH),
            validated.violations.map { it.code }
        )
    }

    @Test
    fun readyWithoutGuidanceContainsOneIdenticalPreparedContext() {
        // Catches rebuilding a second validation context or inventing guidance when none was requested.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(
            100.0,
            SelfMonitoringMeasurementContext.PREMEAL
        )

        val ready = assertIs<ClinicalGroundingResult.Ready>(
            facade.evaluate(ClinicalGroundingInput(measurement))
        )

        assertSame(ready.context, ready.request.context)
        assertTrue(ready.context.guidance.isEmpty())
    }

    @Test
    fun readyWithApprovedGuidancePreservesGuidanceAndCitationOrder() {
        // Catches dropping selected guidance or reordering/relabeling asset-backed rule and guidance citations.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(
            69.0,
            SelfMonitoringMeasurementContext.PREMEAL
        )

        val ready = assertIs<ClinicalGroundingResult.Ready>(
            facade.evaluate(
                ClinicalGroundingInput(
                    measurement,
                    ClinicalGroundingAdversarialFixtures.hypoglycemiaGuidanceInput()
                )
            )
        )

        assertSame(ready.context, ready.request.context)
        assertEquals(
            listOf("HYPO_AWAKE_ORAL_GLUCOSE"),
            ready.context.guidance.map { it.guidanceId }
        )
        assertEquals(
            listOf(
                GroundedSourceCitation(
                    citationId = "rule.SMBG_PREMEAL_GENERAL_TARGET.criterion",
                    ownerType = CitationOwnerType.RULE,
                    ownerId = "SMBG_PREMEAL_GENERAL_TARGET",
                    sourceId = "KDA2025-FULL-V9",
                    location = SourceLocation(
                        pdfPage = 25,
                        printedPage = 48,
                        section = "3-1. 당뇨병 성인에게서 혈당조절 목표"
                    )
                ),
                GroundedSourceCitation(
                    citationId = "rule.SMBG_HYPOGLYCEMIA_LEVEL_2.criterion",
                    ownerType = CitationOwnerType.RULE,
                    ownerId = "SMBG_HYPOGLYCEMIA_LEVEL_2",
                    sourceId = "KDA2025-FULL-V9",
                    location = SourceLocation(
                        pdfPage = 27,
                        printedPage = 53,
                        table = "표 3-2.1 저혈당의 단계별 수준"
                    )
                ),
                GroundedSourceCitation(
                    citationId = "rule.SMBG_HYPOGLYCEMIA_LEVEL_1.criterion",
                    ownerType = CitationOwnerType.RULE,
                    ownerId = "SMBG_HYPOGLYCEMIA_LEVEL_1",
                    sourceId = "KDA2025-FULL-V9",
                    location = SourceLocation(
                        pdfPage = 27,
                        printedPage = 53,
                        table = "표 3-2.1 저혈당의 단계별 수준"
                    )
                ),
                GroundedSourceCitation(
                    citationId = "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts",
                    ownerType = CitationOwnerType.GUIDANCE,
                    ownerId = "HYPO_AWAKE_ORAL_GLUCOSE",
                    sourceId = "KDA2025-FULL-V9",
                    location = SourceLocation(
                        pdfPage = 46,
                        printedPage = 90,
                        section = "5-2. 저혈당관리, 권고 2-1"
                    )
                )
            ),
            ready.context.sourceCitations
        )
    }

    @Test
    fun type2FacadeKeepsPopulationRuleAndSourceProvenanceThroughGroundingV2() {
        val measurement = type2Measurement(145.0, SelfMonitoringMeasurementContext.POSTMEAL_2H)
        val ready = assertIs<ClinicalGroundingResult.Ready>(
            facade.evaluate(ClinicalGroundingInput(measurement))
        )

        assertEquals("TYPE_2_DIABETES", ready.context.measurement.population.diagnosis)
        assertEquals("SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET", ready.context.evaluation.targetRuleId)
        assertEquals(
            listOf("IDF2025-T2-RECOMMENDATIONS", "KDA2025-FULL-V9"),
            ready.context.sourceIds
        )
        assertEquals(
            listOf("SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET", "SMBG_T2_HYPOGLYCEMIA_LEVEL_2", "SMBG_T2_HYPOGLYCEMIA_LEVEL_1"),
            ready.context.sourceCitations.map { it.ownerId }
        )
        assertEquals(41, ready.context.sourceCitations.first().location.pdfPage)
        assertTrue(ready.context.evaluation.individualizationCaution.isNotBlank())
        assertFalse(strictJson.encodeToString(
            com.example.data.clinical.report.GroundedClinicalContext.serializer(),
            ready.context
        ).contains("variantId"))

        val measuredClaim = ready.context.numericClaims.first { it.claimId == "measurement.SELF_MONITORING_INPUT" }
        val report = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 ${measuredClaim.value} ${measuredClaim.unit}입니다.",
            interpretation = "일반 목표 범위와 비교한 결과입니다.",
            actionItems = listOf("개인별 목표와 의료진 지침을 따르세요."),
            numericClaims = listOf(
                ReportedNumericClaim(
                    occurrenceId = "SUMMARY.null.0",
                    approvedClaimId = measuredClaim.claimId,
                    bodyField = ReportBodyField.SUMMARY,
                    actionItemIndex = null,
                    occurrenceIndex = 0,
                    value = measuredClaim.value,
                    unit = measuredClaim.unit,
                    semanticType = measuredClaim.semanticType,
                    ownerType = measuredClaim.ownerType,
                    ownerId = measuredClaim.ownerId,
                    sourceIds = measuredClaim.sourceIds
                )
            ),
            clinicalAssertions = ExpectedAssertionsFactory().create(ready.context)
        )

        val validated = facade.validateReport(ready.context, report)

        assertTrue(validated.safeToDisplay)
        assertSame(report, validated.report)
    }

    @Test
    fun type2FacadeBlocksCrossPopulationRuleIdentityTampering() {
        val ready = assertIs<ClinicalGroundingResult.Ready>(
            facade.evaluate(ClinicalGroundingInput(type2Measurement(145.0, SelfMonitoringMeasurementContext.POSTMEAL_2H)))
        )
        val measuredClaim = ready.context.numericClaims.first { it.claimId == "measurement.SELF_MONITORING_INPUT" }
        val report = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 ${measuredClaim.value} ${measuredClaim.unit}입니다.",
            interpretation = "일반 목표 범위와 비교한 결과입니다.",
            actionItems = emptyList(),
            numericClaims = listOf(
                ReportedNumericClaim(
                    occurrenceId = "SUMMARY.null.0",
                    approvedClaimId = measuredClaim.claimId,
                    bodyField = ReportBodyField.SUMMARY,
                    actionItemIndex = null,
                    occurrenceIndex = 0,
                    value = measuredClaim.value,
                    unit = measuredClaim.unit,
                    semanticType = measuredClaim.semanticType,
                    ownerType = measuredClaim.ownerType,
                    ownerId = measuredClaim.ownerId,
                    sourceIds = measuredClaim.sourceIds
                )
            ),
            clinicalAssertions = ExpectedAssertionsFactory().create(ready.context).copy(
                evaluation = ExpectedAssertionsFactory().create(ready.context).evaluation.copy(
                    targetRuleId = "SMBG_POSTMEAL_2H_GENERAL_TARGET"
                )
            )
        )

        val validated = facade.validateReport(ready.context, report)

        assertFalse(validated.safeToDisplay)
        assertNull(validated.report)
        assertEquals(listOf(GroundingViolationCode.CLASSIFICATION_MISMATCH), validated.violations.map { it.code })
    }

    @Test
    fun explicitlyRequestedGuidanceWithMissingConditionsReturnsInputRequired() {
        // Catches treating a selector request for concrete missing fields as unsupported or as an empty request.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(100.0)

        val required = assertIs<ClinicalGroundingResult.InputRequired>(
            facade.evaluate(
                ClinicalGroundingInput(
                    measurement,
                    ClinicalGroundingAdversarialFixtures.exerciseInput(100.0)
                )
            )
        )

        assertEquals(GroundingReasonCode.MISSING_REQUIRED_INPUT, required.reasonCode)
        assertTrue(required.missingInputs.isNotEmpty())
        assertEquals(
            listOf(
                RequiredInput.EXERCISE_DURATION,
                RequiredInput.EXERCISE_TYPE,
                RequiredInput.INSULIN_ACTION_STATUS
            ),
            required.missingInputs
        )
    }

    @Test
    fun rejectedMeasurementReturnsUnsupportedBeforeGuidanceCanChangeTheReason() {
        // Catches selecting optional guidance before the mandatory measurement evaluation has accepted the input.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(100.0).copy(
            domain = SelfMonitoringMeasurementDomain.PLASMA_DIAGNOSTIC_GLUCOSE
        )
        val guidance = ClinicalGroundingAdversarialFixtures.exerciseInput(100.0).copy(
            measurementDomain = GuidanceMeasurementDomain.PLASMA_DIAGNOSTIC_GLUCOSE,
            automaticInsulinDoseRequested = true
        )

        val result = facade.evaluate(ClinicalGroundingInput(measurement, guidance))

        assertEquals(
            ClinicalGroundingResult.Unsupported(GroundingReasonCode.UNSUPPORTED_MEASUREMENT_DOMAIN),
            result
        )
    }

    @Test
    fun unsupportedGuidanceMapsToTheStableReasonCode() {
        // Catches leaking selector-specific error types or collapsing the dose prohibition into a generic reason.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(100.0)
        val guidance = ClinicalGroundingAdversarialFixtures.exerciseInput(100.0).copy(
            automaticInsulinDoseRequested = true
        )

        val result = facade.evaluate(ClinicalGroundingInput(measurement, guidance))

        assertEquals(
            ClinicalGroundingResult.Unsupported(GroundingReasonCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED),
            result
        )
    }

    @Test
    fun conflictingMeasurementAndGuidanceReturnsInvalidInput() {
        // Catches accepting two conflicting glucose values as a single grounded clinical request.
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(69.0)
        val guidance = ClinicalGroundingAdversarialFixtures.hypoglycemiaGuidanceInput().copy(
            glucoseValue = 68.0
        )

        val conflicting = facade.evaluate(ClinicalGroundingInput(measurement, guidance))

        assertEquals(
            ClinicalGroundingResult.Unsupported(GroundingReasonCode.INVALID_INPUT),
            conflicting
        )
    }

    private inline fun <reified T> assertIs(value: Any?): T {
        assertTrue("Expected ${T::class.java.name}, got ${value?.javaClass?.name}", value is T)
        return value as T
    }

    private fun readyForEightyPremeal(): ClinicalGroundingResult.Ready {
        val measurement = ClinicalGroundingAdversarialFixtures.supportedMeasurement(
            80.0,
            SelfMonitoringMeasurementContext.PREMEAL
        )
        return assertIs(facade.evaluate(ClinicalGroundingInput(measurement)))
    }

    private fun type2Measurement(
        value: Double,
        context: SelfMonitoringMeasurementContext
    ) = SelfMonitoringMeasurementInput(
        value = value,
        unit = "mg/dL",
        domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        measurementContext = context,
        population = SelfMonitoringPopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = SelfMonitoringDiagnosis.TYPE_2_DIABETES,
            pregnancyStatus = SelfMonitoringPregnancyStatus.NOT_PREGNANT
        )
    )

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("clinical-report-fixtures/$name"))
            .readText()
}
