package com.example.data.clinical.evaluation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.Diagnosis
import com.example.data.clinical.reference.common.MeasurementContext
import com.example.data.clinical.reference.common.SelfMonitoringRuleType
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SelfMonitoringEvaluatorTest {
    private val catalog = loadCatalog()
    private val evaluator = SelfMonitoringEvaluator(
        repository = SelfMonitoringReferenceRepository(catalog),
        catalog = catalog
    )

    @Test
    fun fastingValuesReturnIndependentSafetyAndNoActiveTarget() {
        val cases = listOf(
            53.0 to SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA,
            54.0 to SafetyAssessment.HYPOGLYCEMIA_ALERT,
            69.0 to SafetyAssessment.HYPOGLYCEMIA_ALERT,
            70.0 to SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
            79.0 to SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
            80.0 to SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
            130.0 to SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
            131.0 to SafetyAssessment.NO_HYPOGLYCEMIA_ALERT
        )

        cases.forEach { (value, expectedSafety) ->
            val result = evaluator.evaluate(input(value, SelfMonitoringMeasurementContext.FASTING)).requireEvaluated()

            assertEquals(TargetComparison.NO_ACTIVE_TARGET, result.targetComparison)
            assertEquals(expectedSafety, result.safetyAssessment)
            assertEquals(null, result.matchedRuleIds.targetRuleId)
            assertEquals(
                when (expectedSafety) {
                    SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA -> "SMBG_HYPOGLYCEMIA_LEVEL_2"
                    SafetyAssessment.HYPOGLYCEMIA_ALERT -> "SMBG_HYPOGLYCEMIA_LEVEL_1"
                    SafetyAssessment.NO_HYPOGLYCEMIA_ALERT -> null
                },
                result.matchedRuleIds.safetyRuleId
            )
            assertEquals(
                if (expectedSafety == SafetyAssessment.NO_HYPOGLYCEMIA_ALERT) emptyList() else listOf("KDA2025-FULL-V9"),
                result.sourceIds
            )
            assertEquals("mg/dL", result.unit)
            assertEquals(
                "1형당뇨병 성인의 일반적인 혈당 관리 목표와의 비교이며, 개인별 치료 목표는 의료진과 정한 목표가 우선합니다.",
                result.individualizationCaution
            )
        }
    }

    @Test
    fun premealValuesUseTheActiveTargetAndIndependentSafetyRules() {
        val cases = listOf(
            Triple(53.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
            Triple(54.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            Triple(69.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            Triple(70.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(79.0, TargetComparison.BELOW_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(80.0, TargetComparison.WITHIN_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(130.0, TargetComparison.WITHIN_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(131.0, TargetComparison.ABOVE_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT)
        )

        cases.forEach { (value, expectedTarget, expectedSafety) ->
            val result = evaluator.evaluate(input(value, SelfMonitoringMeasurementContext.PREMEAL)).requireEvaluated()

            assertEquals(expectedTarget, result.targetComparison)
            assertEquals(expectedSafety, result.safetyAssessment)
            assertEquals("SMBG_PREMEAL_GENERAL_TARGET", result.matchedRuleIds.targetRuleId)
            assertEquals(
                when (expectedSafety) {
                    SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA -> "SMBG_HYPOGLYCEMIA_LEVEL_2"
                    SafetyAssessment.HYPOGLYCEMIA_ALERT -> "SMBG_HYPOGLYCEMIA_LEVEL_1"
                    SafetyAssessment.NO_HYPOGLYCEMIA_ALERT -> null
                },
                result.matchedRuleIds.safetyRuleId
            )
            assertEquals(listOf("KDA2025-FULL-V9"), result.sourceIds)
        }
    }

    @Test
    fun postmealValuesUseTheExclusiveUpperTargetAndIndependentSafetyRules() {
        val cases = listOf(
            Triple(53.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
            Triple(54.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            Triple(69.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.HYPOGLYCEMIA_ALERT),
            Triple(70.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(179.0, TargetComparison.WITHIN_GENERAL_UPPER_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
            Triple(180.0, TargetComparison.ABOVE_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT)
        )

        cases.forEach { (value, expectedTarget, expectedSafety) ->
            val result = evaluator.evaluate(input(value, SelfMonitoringMeasurementContext.POSTMEAL_2H)).requireEvaluated()

            assertEquals(expectedTarget, result.targetComparison)
            assertEquals(expectedSafety, result.safetyAssessment)
            assertEquals("SMBG_POSTMEAL_2H_GENERAL_TARGET", result.matchedRuleIds.targetRuleId)
            assertEquals(
                when (expectedSafety) {
                    SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA -> "SMBG_HYPOGLYCEMIA_LEVEL_2"
                    SafetyAssessment.HYPOGLYCEMIA_ALERT -> "SMBG_HYPOGLYCEMIA_LEVEL_1"
                    SafetyAssessment.NO_HYPOGLYCEMIA_ALERT -> null
                },
                result.matchedRuleIds.safetyRuleId
            )
            assertEquals(listOf("KDA2025-FULL-V9"), result.sourceIds)
        }
    }

    @Test
    fun rejectsNonFiniteAndNegativeValues() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.1).forEach { value ->
            val result = evaluator.evaluate(input(value = value)).requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.INVALID_INPUT, result.code)
            assertEquals("value", result.field)
        }
    }

    @Test
    fun rejectsUnsupportedMeasurementDomainsWithoutCoercion() {
        listOf(
            SelfMonitoringMeasurementDomain.PLASMA_DIAGNOSTIC_GLUCOSE,
            SelfMonitoringMeasurementDomain.CONTINUOUS_GLUCOSE_MONITORING
        ).forEach { domain ->
            val result = evaluator.evaluate(input(domain = domain)).requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN, result.code)
            assertEquals("domain", result.field)
        }
    }

    @Test
    fun rejectsUnitsUnlessTheyExactlyMatchTheActiveReferenceUnit() {
        listOf("mg/dl", " mg/dL", "mg/dL ", "mmol/L", "").forEach { unit ->
            val result = evaluator.evaluate(input(unit = unit)).requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.UNIT_MISMATCH, result.code)
            assertEquals("unit", result.field)
        }
    }

    @Test
    fun rejectsPregnancyAndUnsupportedOrUnknownPopulations() {
        listOf(
            SelfMonitoringPopulation(AgeGroup.ADULT, SelfMonitoringDiagnosis.TYPE_1_DIABETES, SelfMonitoringPregnancyStatus.PREGNANT),
            SelfMonitoringPopulation(AgeGroup.ADULT, SelfMonitoringDiagnosis.GENERAL_OR_UNKNOWN, SelfMonitoringPregnancyStatus.NOT_PREGNANT),
            SelfMonitoringPopulation(AgeGroup.AGE_UNSPECIFIED, SelfMonitoringDiagnosis.TYPE_1_DIABETES, SelfMonitoringPregnancyStatus.NOT_PREGNANT)
        ).forEach { population ->
            val result = evaluator.evaluate(input(population = population)).requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.UNSUPPORTED_POPULATION, result.code)
            assertEquals("population", result.field)
        }
    }

    @Test
    fun evaluatesAdultNonPregnantType2WithDistinctFastingAndPostmealRules() {
        val fasting = evaluator.evaluate(input(value = 144.0, context = SelfMonitoringMeasurementContext.FASTING, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.WITHIN_GENERAL_TARGET, fasting.targetComparison)
        assertEquals("SMBG_T2_FASTING_GENERAL_TARGET", fasting.matchedRuleIds.targetRuleId)
        assertEquals(listOf("IDF2025-T2-RECOMMENDATIONS"), fasting.targetCriterion?.sourceIds)

        val premeal = evaluator.evaluate(input(value = 70.0, context = SelfMonitoringMeasurementContext.PREMEAL, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.WITHIN_GENERAL_TARGET, premeal.targetComparison)
        assertEquals("SMBG_T2_PREMEAL_GENERAL_TARGET", premeal.matchedRuleIds.targetRuleId)

        val preferred = evaluator.evaluate(input(value = 144.0, context = SelfMonitoringMeasurementContext.POSTMEAL_2H, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.WITHIN_GENERAL_TARGET, preferred.targetComparison)
        assertEquals("SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET", preferred.matchedRuleIds.targetRuleId)

        val acceptable = evaluator.evaluate(input(value = 145.0, context = SelfMonitoringMeasurementContext.POSTMEAL_2H, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.WITHIN_GENERAL_UPPER_TARGET, acceptable.targetComparison)
        assertEquals("SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET", acceptable.matchedRuleIds.targetRuleId)
        assertEquals(listOf("IDF2025-T2-RECOMMENDATIONS"), acceptable.targetCriterion?.sourceIds)

        val acceptableUpperBoundary = evaluator.evaluate(input(value = 160.0, context = SelfMonitoringMeasurementContext.POSTMEAL_2H, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.WITHIN_GENERAL_UPPER_TARGET, acceptableUpperBoundary.targetComparison)
        assertEquals("SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET", acceptableUpperBoundary.matchedRuleIds.targetRuleId)

        val aboveAcceptable = evaluator.evaluate(input(value = 161.0, context = SelfMonitoringMeasurementContext.POSTMEAL_2H, population = type2Population()))
            .requireEvaluated()
        assertEquals(TargetComparison.ABOVE_GENERAL_TARGET, aboveAcceptable.targetComparison)
        assertEquals("SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET", aboveAcceptable.matchedRuleIds.targetRuleId)
    }

    @Test
    fun rejectsUnsupportedMeasurementContext() {
        val result = evaluator.evaluate(input(context = SelfMonitoringMeasurementContext.UNSUPPORTED)).requireRejected()

        assertEquals(SelfMonitoringEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT, result.code)
        assertEquals("measurementContext", result.field)
    }

    @Test
    fun returnsEqualAndDeterministicallySerializableResultsForTheSameInput() {
        val input = input(value = 80.0, context = SelfMonitoringMeasurementContext.PREMEAL)
        val first = evaluator.evaluate(input)
        val second = evaluator.evaluate(input)

        assertEquals(first, second)
        assertEquals(
            Json.encodeToString(SelfMonitoringEvaluationResult.serializer(), first),
            Json.encodeToString(SelfMonitoringEvaluationResult.serializer(), second)
        )
    }

    @Test
    fun returnsAppliedTargetAndSafetyCriteriaForDownstreamGroundingAtEachBoundary() {
        val premealCriterion = AppliedClinicalCriterion(
            ruleId = "SMBG_PREMEAL_GENERAL_TARGET",
            min = 80.0,
            minInclusive = true,
            max = 130.0,
            maxInclusive = true,
            unit = "mg/dL",
            sourceIds = listOf("KDA2025-FULL-V9")
        )
        val postmealCriterion = AppliedClinicalCriterion(
            ruleId = "SMBG_POSTMEAL_2H_GENERAL_TARGET",
            min = null,
            minInclusive = false,
            max = 180.0,
            maxInclusive = false,
            unit = "mg/dL",
            sourceIds = listOf("KDA2025-FULL-V9")
        )
        val safetyCriteria = listOf(
            AppliedClinicalCriterion("SMBG_HYPOGLYCEMIA_LEVEL_2", null, false, 54.0, false, "mg/dL", listOf("KDA2025-FULL-V9")),
            AppliedClinicalCriterion("SMBG_HYPOGLYCEMIA_LEVEL_1", 54.0, true, 70.0, false, "mg/dL", listOf("KDA2025-FULL-V9"))
        )
        val cases = listOf(
            input(54.0, SelfMonitoringMeasurementContext.PREMEAL) to premealCriterion,
            input(70.0, SelfMonitoringMeasurementContext.PREMEAL) to premealCriterion,
            input(80.0, SelfMonitoringMeasurementContext.PREMEAL) to premealCriterion,
            input(130.0, SelfMonitoringMeasurementContext.PREMEAL) to premealCriterion,
            input(180.0, SelfMonitoringMeasurementContext.POSTMEAL_2H) to postmealCriterion
        )

        cases.forEach { (measurement, expectedTarget) ->
            val result = evaluator.evaluate(measurement).requireEvaluated()

            assertEquals(expectedTarget, result.targetCriterion)
            assertEquals(safetyCriteria, result.safetyCriteria)
        }
    }

    @Test
    fun rejectsASelectedSafetyRuleWithAnAbsentOrUnknownOutcomeInsteadOfDefaultingToNoAlert() {
        listOf<String?>(null, "UNKNOWN_SAFETY_OUTCOME").forEach { outcome ->
            val malformedCatalog = catalog.replaceSelfMonitoringRule("SMBG_HYPOGLYCEMIA_LEVEL_1") {
                it.copy(outcome = outcome)
            }

            val result = evaluatorFor(malformedCatalog)
                .evaluate(input(54.0, SelfMonitoringMeasurementContext.PREMEAL))
                .requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
            assertEquals("reference.ruleId", result.field)
        }
    }

    @Test
    fun rejectsMalformedMandatorySafetyOutcomesBeforeValueMatching() {
        val cases = listOf(
            Triple("SMBG_HYPOGLYCEMIA_LEVEL_1", null, 70.0),
            Triple("SMBG_HYPOGLYCEMIA_LEVEL_2", "UNKNOWN_SAFETY_OUTCOME", 100.0),
            Triple("SMBG_HYPOGLYCEMIA_LEVEL_1", "UNKNOWN_SAFETY_OUTCOME", 53.0),
            Triple("SMBG_HYPOGLYCEMIA_LEVEL_2", null, 54.0)
        )

        cases.forEach { (ruleId, outcome, value) ->
            val malformedCatalog = catalog.replaceSelfMonitoringRule(ruleId) { it.copy(outcome = outcome) }

            val result = evaluatorFor(malformedCatalog)
                .evaluate(input(value, SelfMonitoringMeasurementContext.PREMEAL))
                .requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
            assertEquals("reference.ruleId", result.field)
        }
    }

    @Test
    fun rejectsCrossVariantRuleBindingDuringEvaluation() {
        val malformedCatalog = catalog.copy(
            selfMonitoring = catalog.selfMonitoring.copy(
                populationVariants = catalog.selfMonitoring.populationVariants.map { variant ->
                    if (variant.population.diagnosis == Diagnosis.TYPE_2_DIABETES) {
                        variant.copy(
                            ruleBindings = variant.ruleBindings.copy(
                                premealTargetRuleId = "SMBG_PREMEAL_GENERAL_TARGET"
                            )
                        )
                    } else {
                        variant
                    }
                }
            )
        )

        val result = evaluatorFor(malformedCatalog)
            .evaluate(input(value = 100.0, context = SelfMonitoringMeasurementContext.PREMEAL, population = type2Population()))
            .requireRejected()

        assertEquals(SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
        assertEquals("reference.ruleId", result.field)
    }

    @Test
    fun rejectsMissingOrWrongDomainMandatoryRulesAsReferenceIntegrityFailures() {
        val missingRuleCatalog = catalog.copy(
            selfMonitoring = catalog.selfMonitoring.copy(
                populationVariants = catalog.selfMonitoring.populationVariants.map { variant ->
                    variant.copy(
                        rules = variant.rules.filterNot { it.ruleId == "SMBG_HYPOGLYCEMIA_LEVEL_2" }
                    )
                }
            )
        )
        val wrongDomainCatalog = missingRuleCatalog.copy(
            cgm = missingRuleCatalog.cgm.copy(
                rules = missingRuleCatalog.cgm.rules.mapIndexed { index, rule ->
                    if (index == 0) rule.copy(ruleId = "SMBG_HYPOGLYCEMIA_LEVEL_2") else rule
                }
            )
        )

        listOf(missingRuleCatalog, wrongDomainCatalog).forEach { malformedCatalog ->
            val result = evaluatorFor(malformedCatalog)
                .evaluate(input(53.0, SelfMonitoringMeasurementContext.FASTING))
                .requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
            assertEquals("reference.ruleId", result.field)
        }
    }

    @Test
    fun rejectsMandatorySafetyRulesWithTheWrongTypeContextOrPopulation() {
        val malformedCatalogs = listOf(
            catalog.replaceSelfMonitoringRule("SMBG_HYPOGLYCEMIA_LEVEL_1") {
                it.copy(ruleType = SelfMonitoringRuleType.TARGET_COMPARISON)
            },
            catalog.replaceSelfMonitoringRule("SMBG_HYPOGLYCEMIA_LEVEL_1") {
                it.copy(measurementContext = MeasurementContext.FASTING)
            },
            catalog.replaceSelfMonitoringRule("SMBG_HYPOGLYCEMIA_LEVEL_1") {
                it.copy(population = it.population.copy(ageGroup = AgeGroup.AGE_UNSPECIFIED))
            }
        )

        malformedCatalogs.forEach { malformedCatalog ->
            val result = evaluatorFor(malformedCatalog)
                .evaluate(input(54.0, SelfMonitoringMeasurementContext.PREMEAL))
                .requireRejected()

            assertEquals(SelfMonitoringEvaluationErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
            assertEquals("reference.ruleId", result.field)
        }
    }

    private fun input(
        value: Double = 100.0,
        context: SelfMonitoringMeasurementContext = SelfMonitoringMeasurementContext.PREMEAL,
        unit: String = "mg/dL",
        domain: SelfMonitoringMeasurementDomain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        population: SelfMonitoringPopulation = SelfMonitoringPopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = SelfMonitoringDiagnosis.TYPE_1_DIABETES,
            pregnancyStatus = SelfMonitoringPregnancyStatus.NOT_PREGNANT
        )
    ) = SelfMonitoringMeasurementInput(
        value = value,
        unit = unit,
        domain = domain,
        measurementContext = context,
        population = population
    )

    private fun type2Population() = SelfMonitoringPopulation(
        ageGroup = AgeGroup.ADULT,
        diagnosis = SelfMonitoringDiagnosis.TYPE_2_DIABETES,
        pregnancyStatus = SelfMonitoringPregnancyStatus.NOT_PREGNANT
    )

    private fun loadCatalog() = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()

    private fun evaluatorFor(catalog: ReferenceCatalog) = SelfMonitoringEvaluator(
        repository = SelfMonitoringReferenceRepository(catalog),
        catalog = catalog
    )

    private fun ReferenceCatalog.replaceSelfMonitoringRule(
        ruleId: String,
        transform: (com.example.data.clinical.reference.common.SelfMonitoringRule) -> com.example.data.clinical.reference.common.SelfMonitoringRule
    ) = copy(
        selfMonitoring = selfMonitoring.copy(
            populationVariants = selfMonitoring.populationVariants.map { variant ->
                variant.copy(
                    rules = variant.rules.map { rule -> if (rule.ruleId == ruleId) transform(rule) else rule }
                )
            }
        )
    )

    private fun SelfMonitoringEvaluationResult.requireEvaluated(): SelfMonitoringEvaluation =
        (this as SelfMonitoringEvaluationResult.Evaluated).evaluation

    private fun SelfMonitoringEvaluationResult.requireRejected(): SelfMonitoringEvaluationResult.Rejected =
        this as SelfMonitoringEvaluationResult.Rejected
}
