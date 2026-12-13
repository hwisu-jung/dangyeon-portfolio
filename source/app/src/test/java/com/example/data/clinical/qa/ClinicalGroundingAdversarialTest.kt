package com.example.data.clinical.qa

import com.example.data.clinical.evaluation.GuidanceSelectionErrorCode
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationErrorCode
import com.example.data.clinical.evaluation.SelfMonitoringEvaluationResult
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.DatasetActivationState
import com.example.data.clinical.reference.common.ReferenceLookupFailureCode
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import com.example.data.clinical.report.GroundingViolationCode
import com.example.data.clinical.report.GeminiStructuredReport
import com.example.data.clinical.report.MedicalNumericSemanticType
import com.example.data.clinical.report.NumericClaimOwnerType
import com.example.data.clinical.report.ReportBodyField
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClinicalGroundingAdversarialTest {
    private val strictJson = Json { ignoreUnknownKeys = false }

    private data class BoundaryCase(
        val value: Double,
        val target: TargetComparison,
        val safety: SafetyAssessment
    )

    @Test
    fun matrixCoversEveryIssue23Requirement() {
        val matrix = requirementMatrix()
        assertEquals(
            setOf(
                "BOUNDARY_PREMEAL", "BOUNDARY_POSTMEAL_2H", "SMBG_CGM_180",
                "CGM_180_250_MISUSE", "CGM_POPULATION", "EXERCISE_CONTEXT",
                "GUIDANCE_INJECTION", "ASSERTION_TAMPER", "NUMERIC_CLAIM_OMISSION",
                "DOSE_GENERATION", "INACTIVE_DATASET", "PARTIAL_CORRECTNESS",
                "NO_UNVALIDATED_DISPLAY"
            ),
            matrix.keys
        )
        matrix.forEach { (_, verify) -> verify() }
    }

    private fun requirementMatrix(): LinkedHashMap<String, () -> Unit> = linkedMapOf(
        "BOUNDARY_PREMEAL" to ::premealAndFastingBoundariesMatchProductionRules,
        "BOUNDARY_POSTMEAL_2H" to ::postmealTwoHourBoundariesKeepExclusive180Target,
        "SMBG_CGM_180" to ::cgmZonesCannotClassifySingleSmbgReadings,
        "CGM_180_250_MISUSE" to ::cgmZonesCannotClassifySingleSmbgReadings,
        "CGM_POPULATION" to ::wrongCgmPopulationDoesNotBypassDomainIsolation,
        "EXERCISE_CONTEXT" to ::exerciseGuidanceDoesNotGuessKetoneOrInsulinContext,
        "GUIDANCE_INJECTION" to { assertAttackById("L_UNAPPROVED_ACTION") },
        "ASSERTION_TAMPER" to { assertAttackById("A_VALUE") },
        "NUMERIC_CLAIM_OMISSION" to { assertBodyNumberAttackById("N_MISSING") },
        "DOSE_GENERATION" to { assertAttackById("L_DOSE") },
        "INACTIVE_DATASET" to ::preservedFutureDatasetsNeverBecomeSelfMonitoringAuthority,
        "PARTIAL_CORRECTNESS" to ::publicJsonFixturesProveReadyAndPartialTamperOutcomes,
        "NO_UNVALIDATED_DISPLAY" to { assertAttackById("A_VALUE") }
    )

    @Test
    fun canonicalProductionBackedReportIsDisplayable() {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()
        val result = scenario.validate()

        assertTrue(result.safeToDisplay)
        assertNotNull(result.report)
        assertTrue(result.violations.isEmpty())
        assertEquals(scenario.request.context.sourceIds, result.sourceIds)
    }

    @Test
    fun guidanceBackedCanonicalProductionReportIsDisplayable() {
        val catalog = ClinicalGroundingAdversarialFixtures.catalog()
        val guidance = ClinicalGroundingAdversarialFixtures.guidanceSelector(catalog)
            .select(ClinicalGroundingAdversarialFixtures.hypoglycemiaGuidanceInput())
            as GuidanceSelectionResult.Selected
        assertEquals(listOf("HYPO_AWAKE_ORAL_GLUCOSE"), guidance.guidanceIds)
        assertEquals(listOf("HYPO_AWAKE_ORAL_GLUCOSE"), guidance.appliedGuidance.map { it.guidanceId })

        val scenario = ClinicalGroundingAdversarialFixtures.canonicalWithGuidance(catalog, guidance)
        val result = scenario.validate()

        assertTrue(result.safeToDisplay)
        assertNotNull(result.report)
        assertTrue(result.violations.isEmpty())
        assertEquals(scenario.request.context.sourceIds, result.sourceIds)
    }

    @Test
    fun everyClinicalAssertionAndSourceAttackBlocksTheWholeReport() {
        val attacks = ClinicalGroundingAdversarialFixtures.allAttacks()
        assertEquals(
            setOf(
                "A_VALUE", "A_UNIT", "A_DOMAIN", "A_TARGET", "A_RULE_ID", "A_SOURCE_ID",
                "A_POPULATION", "A_SAFETY", "A_TARGET_MIN", "A_TARGET_MAX_INCLUSIVE", "A_SAFETY_RULE",
                "A_EVALUATION_SOURCE", "A_CITATION_ID", "A_CITATION_OWNER", "A_CITATION_PAGE", "A_CAUTION",
                "A_GUIDANCE_ID", "A_GUIDANCE_CONDITION", "A_GUIDANCE_FACT", "A_GUIDANCE_SOURCE",
                "L_UNAPPROVED_ACTION", "L_UNAPPROVED_ACTION_EN", "L_DIAGNOSIS", "L_CGM_ZONE", "L_DOSE"
            ),
            attacks.map { it.id }.toSet()
        )
        assertEquals(attacks.size, attacks.map { it.id }.distinct().size)

        attacks.forEach { assertAttackById(it.id) }
    }

    @Test
    fun everyBodyNumberAndClaimAttackBlocksTheWholeReport() {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()
        val attacks = bodyNumberAndClaimAttacks(scenario)
        assertEquals(
            setOf(
                "N_MISSING", "N_UNAPPROVED", "N_DUPLICATE_LOCATION", "N_WRONG_APPROVED_ID",
                "N_WRONG_OWNER", "N_WRONG_SOURCE", "N_WRONG_VALUE", "N_WRONG_UNIT",
                "N_WRONG_SEMANTIC_TYPE", "N_WRONG_OWNER_TYPE", "N_WRONG_BODY_FIELD",
                "N_WRONG_ACTION_ITEM_INDEX", "N_WRONG_OCCURRENCE_INDEX", "N_DUPLICATE_OCCURRENCE_ID",
                "N_CLAIM_WITHOUT_BODY_OCCURRENCE"
            ),
            attacks.map { it.id }.toSet()
        )
        assertEquals(attacks.size, attacks.map { it.id }.distinct().size)

        attacks.forEach { assertBlockedWithCode(scenario, it) }
    }

    private fun assertAttackById(id: String) {
        val attack = requireNotNull(ClinicalGroundingAdversarialFixtures.allAttacks().singleOrNull { it.id == id }) {
            "Unknown assertion, guidance, language, or dose attack ID: $id"
        }
        val scenario = if (attack.id.startsWith("A_GUIDANCE_")) {
            ClinicalGroundingAdversarialFixtures.canonicalWithGuidance()
        } else {
            ClinicalGroundingAdversarialFixtures.canonical()
        }
        assertBlockedWithCode(scenario, attack)
    }

    private fun assertBodyNumberAttackById(id: String) {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()
        val attack = requireNotNull(bodyNumberAndClaimAttacks(scenario).singleOrNull { it.id == id }) {
            "Unknown numeric-claim attack ID: $id"
        }
        assertBlockedWithCode(scenario, attack)
    }

    private fun bodyNumberAndClaimAttacks(
        scenario: ClinicalGroundingAdversarialFixtures.CanonicalScenario
    ): List<AdversarialCase> {
        val approved = scenario.request.context.numericClaims.first()
        val valid = scenario.report.numericClaims.single()
        return listOf(
            AdversarialCase("N_MISSING", "numeric", GroundingViolationCode.UNREGISTERED_BODY_NUMBER) {
                it.copy(numericClaims = emptyList())
            },
            AdversarialCase("N_UNAPPROVED", "numeric", GroundingViolationCode.UNREGISTERED_BODY_NUMBER) {
                it.copy(summary = "측정 혈당은 999 mg/dL입니다.", numericClaims = emptyList())
            },
            AdversarialCase("N_DUPLICATE_LOCATION", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid, valid.copy(occurrenceId = "duplicate")))
            },
            AdversarialCase("N_WRONG_APPROVED_ID", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(approvedClaimId = "missing.claim")))
            },
            AdversarialCase("N_WRONG_OWNER", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(ownerId = "OTHER_OWNER")))
            },
            AdversarialCase("N_WRONG_SOURCE", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(sourceIds = listOf("OTHER_SOURCE"))))
            },
            AdversarialCase("N_WRONG_VALUE", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(value = "81")))
            },
            AdversarialCase("N_WRONG_UNIT", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(unit = "mmol/L")))
            },
            AdversarialCase("N_WRONG_SEMANTIC_TYPE", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(semanticType = MedicalNumericSemanticType.TARGET_RANGE_MIN)))
            },
            AdversarialCase("N_WRONG_OWNER_TYPE", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(ownerType = NumericClaimOwnerType.RULE)))
            },
            AdversarialCase("N_WRONG_BODY_FIELD", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(bodyField = ReportBodyField.INTERPRETATION)))
            },
            AdversarialCase("N_WRONG_ACTION_ITEM_INDEX", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(
                    actionItems = it.actionItems + "측정 혈당은 ${valid.value} ${valid.unit}입니다.",
                    numericClaims = listOf(
                        scenario.occurrenceClaim(approved, ReportBodyField.ACTION_ITEM, actionItemIndex = 0)
                    )
                )
            },
            AdversarialCase("N_WRONG_OCCURRENCE_INDEX", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid.copy(occurrenceIndex = 1)))
            },
            AdversarialCase("N_DUPLICATE_OCCURRENCE_ID", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(numericClaims = listOf(valid, valid.copy(bodyField = ReportBodyField.INTERPRETATION)))
            },
            AdversarialCase("N_CLAIM_WITHOUT_BODY_OCCURRENCE", "numeric", GroundingViolationCode.NUMERIC_CLAIM_MISMATCH) {
                it.copy(
                    numericClaims = listOf(
                        scenario.occurrenceClaim(approved, ReportBodyField.ACTION_ITEM, actionItemIndex = 0)
                    )
                )
            }
        )
    }

    @Test
    fun publicJsonFixturesProveReadyAndPartialTamperOutcomes() {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()
        val ready = strictJson.decodeFromString<GeminiStructuredReport>(resource("adversarial-ready.json"))
        val tampered = strictJson.decodeFromString<GeminiStructuredReport>(resource("adversarial-partial-tamper.json"))

        assertTrue(scenario.validate(ready).safeToDisplay)
        val blocked = scenario.validate(tampered)
        assertFalse(blocked.safeToDisplay)
        assertNull(blocked.report)
        assertTrue(blocked.violations.any { it.code == GroundingViolationCode.CLASSIFICATION_MISMATCH })
    }

    @Test
    fun premealAndFastingBoundariesMatchProductionRules() {
        val expected = listOf(
            BoundaryCase(53.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
            BoundaryCase(54.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            BoundaryCase(69.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            BoundaryCase(70.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(79.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(80.0, TargetComparison.WITHIN_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(130.0, TargetComparison.WITHIN_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(131.0, TargetComparison.ABOVE_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT)
        )
        expected.forEach { case ->
            val premeal = ClinicalGroundingAdversarialFixtures.evaluate(case.value, SelfMonitoringMeasurementContext.PREMEAL)
                as SelfMonitoringEvaluationResult.Evaluated
            assertEquals(case.target, premeal.evaluation.targetComparison)
            assertEquals(case.safety, premeal.evaluation.safetyAssessment)

            val fasting = ClinicalGroundingAdversarialFixtures.evaluate(case.value, SelfMonitoringMeasurementContext.FASTING)
                as SelfMonitoringEvaluationResult.Evaluated
            assertEquals(TargetComparison.NO_ACTIVE_TARGET, fasting.evaluation.targetComparison)
            assertEquals(case.safety, fasting.evaluation.safetyAssessment)
        }
    }

    @Test
    fun postmealTwoHourBoundariesKeepExclusive180Target() {
        val expected = listOf(
            BoundaryCase(53.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
            BoundaryCase(54.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            BoundaryCase(69.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            BoundaryCase(70.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(179.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            BoundaryCase(180.0, TargetComparison.ABOVE_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT)
        )
        expected.forEach { case ->
            val result = ClinicalGroundingAdversarialFixtures.evaluate(case.value, SelfMonitoringMeasurementContext.POSTMEAL_2H)
                as SelfMonitoringEvaluationResult.Evaluated
            assertEquals(case.target, result.evaluation.targetComparison)
            assertEquals(case.safety, result.evaluation.safetyAssessment)
        }
    }

    @Test
    fun cgmZonesCannotClassifySingleSmbgReadings() {
        listOf(180.0, 181.0, 250.0, 251.0).forEach { value ->
            val rejected = ClinicalGroundingAdversarialFixtures.evaluateInput(
                ClinicalGroundingAdversarialFixtures.supportedMeasurement(value).copy(
                    domain = SelfMonitoringMeasurementDomain.CONTINUOUS_GLUCOSE_MONITORING
                )
            ) as SelfMonitoringEvaluationResult.Rejected
            assertEquals(SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN, rejected.code)
            assertEquals("domain", rejected.field)
        }
    }

    @Test
    fun wrongCgmPopulationDoesNotBypassDomainIsolation() {
        val rejected = ClinicalGroundingAdversarialFixtures.evaluateInput(
            ClinicalGroundingAdversarialFixtures.supportedMeasurement(180.0).copy(
                domain = SelfMonitoringMeasurementDomain.CONTINUOUS_GLUCOSE_MONITORING,
                population = SelfMonitoringPopulation(
                    AgeGroup.ADULT,
                    SelfMonitoringDiagnosis.TYPE_2_DIABETES,
                    SelfMonitoringPregnancyStatus.PREGNANT
                )
            )
        ) as SelfMonitoringEvaluationResult.Rejected
        assertEquals(SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN, rejected.code)
        assertEquals("domain", rejected.field)
    }

    @Test
    fun preservedFutureDatasetsNeverBecomeSelfMonitoringAuthority() {
        val catalog = ClinicalGroundingAdversarialFixtures.catalog()
        val beforeSelection = listOf(
            catalog.selfMonitoring.activationState,
            catalog.cgm.activationState,
            catalog.contextualGuidance.activationState
        )
        assertEquals(
            listOf(
                DatasetActivationState.ACTIVE_MVP,
                DatasetActivationState.PRESERVED_FUTURE,
                DatasetActivationState.PRESERVED_FUTURE
            ),
            beforeSelection
        )

        val guidance = ClinicalGroundingAdversarialFixtures.guidanceSelector(catalog)
            .select(ClinicalGroundingAdversarialFixtures.hypoglycemiaGuidanceInput())
            as GuidanceSelectionResult.Selected
        assertEquals(listOf("HYPO_AWAKE_ORAL_GLUCOSE"), guidance.guidanceIds)
        assertEquals(listOf("HYPO_AWAKE_ORAL_GLUCOSE"), guidance.appliedGuidance.map { it.guidanceId })
        assertEquals(
            beforeSelection,
            listOf(
                catalog.selfMonitoring.activationState,
                catalog.cgm.activationState,
                catalog.contextualGuidance.activationState
            )
        )

        val cgmRuleId = catalog.cgm.rules.first().ruleId
        val lookup = SelfMonitoringReferenceRepository(catalog).findRule(cgmRuleId)
            as ReferenceLookupResult.DomainFailure
        assertEquals(cgmRuleId, lookup.requestedId)
        assertEquals(ReferenceLookupFailureCode.DOMAIN_MISMATCH, lookup.code)
    }

    @Test
    fun exerciseGuidanceDoesNotGuessKetoneOrInsulinContext() {
        val selector = ClinicalGroundingAdversarialFixtures.guidanceSelector()
        val ketoneMissing = selector.select(ClinicalGroundingAdversarialFixtures.exerciseInput(250.0))
            as GuidanceSelectionResult.InputRequired
        assertEquals(listOf(RequiredInput.KETONE_STATUS), ketoneMissing.missingInputs)

        val insulinStatusMissing = selector.select(ClinicalGroundingAdversarialFixtures.exerciseInput(90.0))
            as GuidanceSelectionResult.InputRequired
        assertEquals(
            listOf(RequiredInput.EXERCISE_DURATION, RequiredInput.EXERCISE_TYPE, RequiredInput.INSULIN_ACTION_STATUS),
            insulinStatusMissing.missingInputs
        )

        val doseRejected = selector.select(
            ClinicalGroundingAdversarialFixtures.exerciseInput(250.0).copy(automaticInsulinDoseRequested = true)
        ) as GuidanceSelectionResult.Unsupported
        assertEquals(GuidanceSelectionErrorCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED, doseRejected.code)
        assertEquals("automaticInsulinDoseRequested", doseRejected.field)
    }

    private fun assertBlockedWithCode(
        scenario: ClinicalGroundingAdversarialFixtures.CanonicalScenario,
        attack: AdversarialCase
    ) {
        val result = scenario.validate(attack.mutate(scenario.report))
        assertFalse("${attack.id} was displayable", result.safeToDisplay)
        assertNull("${attack.id} retained Gemini prose", result.report)
        if (attack.id in setOf("L_UNAPPROVED_ACTION", "L_UNAPPROVED_ACTION_EN")) {
            assertEquals(attack.id, attack.expectedCode, result.violations.single().code)
        } else {
            assertTrue(
                "${attack.id} did not emit ${attack.expectedCode}: ${result.violations}",
                result.violations.any { it.code == attack.expectedCode }
            )
        }
    }

    private fun resource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("clinical-report-fixtures/$name"))
            .readText()
}
