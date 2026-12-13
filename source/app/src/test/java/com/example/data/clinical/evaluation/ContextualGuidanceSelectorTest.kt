package com.example.data.clinical.evaluation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.RiskGroup
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContextualGuidanceSelectorTest {
    private val catalog = loadCatalog()
    private val selector = selectorFor(catalog)

    @Test
    fun selectsEveryEligibleHypoglycemiaGuidanceWithoutInventingFacts() {
        val awake = selector.select(
            input(
                value = 69.0,
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT
            )
        ).requireSelected()
        assertEquals(listOf("HYPO_AWAKE_ORAL_GLUCOSE"), awake.guidanceIds)
        assertEquals(listOf("KDA2025-FULL-V9"), awake.sourceIds)
        assertEquals(
            """{"oralGlucoseGrams":{"min":15,"minInclusive":true,"max":20,"maxInclusive":true},"recheckMinutes":15,"repeatIfNotRecovered":true}""",
            awake.appliedGuidance.single().approvedFacts.toString()
        )
        assertEquals(70.0, awake.appliedGuidance.single().criterion.glucoseThreshold?.max)

        val recurrence = selector.select(
            input(
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                insulinOrSecretagogueUse = true,
                recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED
            )
        ).requireSelected()
        assertEquals(listOf("HYPO_RECURRENCE_FOLLOW_UP"), recurrence.guidanceIds)

        val glucagon = selector.select(
            input(
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                insulinUse = true,
                highHypoglycemiaRisk = true
            )
        ).requireSelected()
        assertEquals(listOf("HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS"), glucagon.guidanceIds)
        assertFalse(glucagon.appliedGuidance.single().approvedFacts.toString().contains("dose", ignoreCase = true))
    }

    @Test
    fun resultsAreDeterministicAndSerializable() {
        val input = input(
            value = 69.0,
            context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
            consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT
        )
        val first = selector.select(input)
        val second = selector.select(input)
        assertEquals(first, second)
        assertEquals(
            Json.encodeToString(GuidanceSelectionResult.serializer(), first),
            Json.encodeToString(GuidanceSelectionResult.serializer(), second)
        )
    }

    @Test
    fun selectsAllEligibleHypoglycemiaGuidanceInApprovedOrder() {
        val selected = selector.select(
            input(
                value = 69.0,
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT,
                insulinOrSecretagogueUse = true,
                recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED,
                insulinUse = true,
                highHypoglycemiaRisk = true
            )
        ).requireSelected()

        val expectedIds = listOf(
            "HYPO_AWAKE_ORAL_GLUCOSE",
            "HYPO_RECURRENCE_FOLLOW_UP",
            "HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS"
        )
        assertEquals(expectedIds, selected.guidanceIds)
        assertEquals(expectedIds, selected.appliedGuidance.map { it.guidanceId })
        assertEquals(listOf("KDA2025-FULL-V9"), selected.sourceIds)
    }

    @Test
    fun selectsEveryPreExercisePartitionAtExactApprovedBoundaries() {
        val cases = listOf(
            input(89.9, GuidanceContext.PRE_EXERCISE, exerciseDurationMinutes = 30, exerciseIntensity = ExerciseIntensity.HIGH, insulinActionStatus = InsulinActionStatus.ACTIVE) to
                "EXERCISE_BELOW_90_CARBOHYDRATE",
            input(90.0, GuidanceContext.PRE_EXERCISE, exerciseDurationMinutes = 30, exerciseType = ExerciseType.AEROBIC, insulinActionStatus = InsulinActionStatus.ACTIVE) to
                "EXERCISE_90_TO_150_CARBOHYDRATE",
            input(149.9, GuidanceContext.PRE_EXERCISE, exerciseDurationMinutes = 30, exerciseType = ExerciseType.MIXED, insulinActionStatus = InsulinActionStatus.NOT_ACTIVE) to
                "EXERCISE_90_TO_150_CARBOHYDRATE",
            input(150.0, GuidanceContext.PRE_EXERCISE, exerciseContextConfirmed = true) to
                "EXERCISE_150_TO_250_DELAY_CARBOHYDRATE",
            input(249.9, GuidanceContext.PRE_EXERCISE, exerciseContextConfirmed = true) to
                "EXERCISE_150_TO_250_DELAY_CARBOHYDRATE",
            input(250.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.MODERATE_OR_LARGE) to
                "EXERCISE_250_TO_350_STOP_FOR_KETONES",
            input(250.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.NONE_OR_TRACE, exerciseIntensity = ExerciseIntensity.HIGH) to
                "EXERCISE_250_TO_350_NO_KETONES",
            input(349.9, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.NONE_OR_TRACE, exerciseIntensity = ExerciseIntensity.HIGH) to
                "EXERCISE_250_TO_350_NO_KETONES",
            input(350.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.MODERATE_OR_LARGE) to
                "EXERCISE_AT_LEAST_350_STOP_FOR_KETONES",
            input(350.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.NONE_OR_TRACE, exerciseIntensity = ExerciseIntensity.LOW_OR_MODERATE) to
                "EXERCISE_AT_LEAST_350_NO_KETONES"
        )

        cases.forEach { (measurement, guidanceId) ->
            val selected = selector.select(measurement).requireSelected()
            assertEquals(listOf(guidanceId), selected.guidanceIds)
            assertEquals(guidanceId, selected.appliedGuidance.single().guidanceId)
            assertEquals(listOf("KDA2025-FULL-V9"), selected.sourceIds)
        }
    }

    @Test
    fun returnsOrderedMissingInputsForTheSelectedExercisePartitionWithoutGuessing() {
        val cases = listOf(
            89.0 to listOf(RequiredInput.EXERCISE_DURATION, RequiredInput.EXERCISE_INTENSITY, RequiredInput.INSULIN_ACTION_STATUS),
            90.0 to listOf(RequiredInput.EXERCISE_DURATION, RequiredInput.EXERCISE_TYPE, RequiredInput.INSULIN_ACTION_STATUS),
            150.0 to listOf(RequiredInput.EXERCISE_CONTEXT_CONFIRMED),
            250.0 to listOf(RequiredInput.KETONE_STATUS),
            350.0 to listOf(RequiredInput.KETONE_STATUS)
        )

        cases.forEach { (value, missing) ->
            assertEquals(missing, selector.select(input(value, GuidanceContext.PRE_EXERCISE)).requireInputRequired().missingInputs)
        }
        assertEquals(
            listOf(RequiredInput.EXERCISE_INTENSITY),
            selector.select(input(250.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.NONE_OR_TRACE))
                .requireInputRequired().missingInputs
        )
    }

    @Test
    fun returnsOrderedMissingHypoglycemiaInputsWithoutInferringConditionValues() {
        val cases = listOf(
            input(69.0, GuidanceContext.HYPOGLYCEMIA_MANAGEMENT) to listOf(RequiredInput.CONSCIOUSNESS_STATUS),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED) to listOf(RequiredInput.INSULIN_OR_SECRETAGOGUE_USE),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, insulinOrSecretagogueUse = true) to listOf(RequiredInput.RECOVERY_STATUS),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, highHypoglycemiaRisk = true) to listOf(RequiredInput.INSULIN_USE),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, insulinUse = true) to listOf(RequiredInput.HIGH_HYPOGLYCEMIA_RISK)
        )
        cases.forEach { (request, expected) ->
            assertEquals(expected, selector.select(request).requireInputRequired().missingInputs)
        }
    }

    @Test
    fun accumulatesMissingInputsAcrossEveryTriggeredHypoglycemiaGuidanceInApprovedOrder() {
        val result = selector.select(
            input(
                value = 69.0,
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED,
                insulinUse = true
            )
        ).requireInputRequired()

        assertEquals(
            listOf(
                RequiredInput.CONSCIOUSNESS_STATUS,
                RequiredInput.INSULIN_OR_SECRETAGOGUE_USE,
                RequiredInput.HIGH_HYPOGLYCEMIA_RISK
            ),
            result.missingInputs
        )
    }

    @Test
    fun doesNotRequestInputsForHypoglycemiaGuidanceThatKnownContextHasNotTriggered() {
        assertEquals(
            listOf(RequiredInput.CONSCIOUSNESS_STATUS),
            selector.select(input(69.0, GuidanceContext.HYPOGLYCEMIA_MANAGEMENT))
                .requireInputRequired().missingInputs
        )
    }

    @Test
    fun explicitNonmatchingHypoglycemiaConditionsDoNotTriggerCompanionInputs() {
        val nonmatchingInputs = listOf(
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, insulinOrSecretagogueUse = false),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, recoveryStatus = RecoveryStatus.NOT_RECOVERED),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, insulinUse = false),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, highHypoglycemiaRisk = false)
        )

        nonmatchingInputs.forEach { request ->
            assertEquals(
                GuidanceSelectionErrorCode.NO_MATCHING_GUIDANCE,
                selector.select(request).requireUnsupported().code
            )
        }
    }

    @Test
    fun nonmatchingSecondaryConditionsDoNotAddMissingInputsToTriggeredAwakeGuidance() {
        val result = selector.select(
            input(
                value = 69.0,
                context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
                insulinOrSecretagogueUse = false,
                recoveryStatus = RecoveryStatus.NOT_RECOVERED,
                insulinUse = false,
                highHypoglycemiaRisk = false
            )
        ).requireInputRequired()

        assertEquals(listOf(RequiredInput.CONSCIOUSNESS_STATUS), result.missingInputs)
    }

    @Test
    fun rejectsInvalidOrUnsupportedClinicalInputBeforeSelection() {
        val cases = listOf(
            input(Double.NaN, GuidanceContext.PRE_EXERCISE) to GuidanceSelectionErrorCode.INVALID_INPUT,
            input(Double.POSITIVE_INFINITY, GuidanceContext.PRE_EXERCISE) to GuidanceSelectionErrorCode.INVALID_INPUT,
            input(-0.1, GuidanceContext.PRE_EXERCISE) to GuidanceSelectionErrorCode.INVALID_INPUT,
            input(null, GuidanceContext.PRE_EXERCISE) to GuidanceSelectionErrorCode.INVALID_INPUT,
            input(100.0, GuidanceContext.PRE_EXERCISE, exerciseDurationMinutes = 0) to GuidanceSelectionErrorCode.INVALID_INPUT,
            input(100.0, GuidanceContext.PRE_EXERCISE, unit = "mmol/L") to GuidanceSelectionErrorCode.UNIT_MISMATCH,
            input(100.0, GuidanceContext.PRE_EXERCISE, domain = GuidanceMeasurementDomain.PLASMA_DIAGNOSTIC_GLUCOSE) to GuidanceSelectionErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN,
            input(100.0, GuidanceContext.PRE_EXERCISE, domain = GuidanceMeasurementDomain.CONTINUOUS_GLUCOSE_MONITORING) to GuidanceSelectionErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN,
            input(100.0, GuidanceContext.UNSUPPORTED) to GuidanceSelectionErrorCode.UNSUPPORTED_CONTEXT,
            input(100.0, GuidanceContext.PRE_EXERCISE, population = GuidancePopulation(AgeGroup.ADULT, GuidanceDiagnosis.UNKNOWN, GuidancePregnancyStatus.NOT_PREGNANT)) to GuidanceSelectionErrorCode.UNSUPPORTED_POPULATION,
            input(100.0, GuidanceContext.PRE_EXERCISE, population = GuidancePopulation(AgeGroup.ADULT, GuidanceDiagnosis.DIAGNOSED_DIABETES, GuidancePregnancyStatus.PREGNANT)) to GuidanceSelectionErrorCode.UNSUPPORTED_POPULATION,
            input(100.0, GuidanceContext.PRE_EXERCISE, population = GuidancePopulation(AgeGroup.AGE_UNSPECIFIED, GuidanceDiagnosis.DIAGNOSED_DIABETES, GuidancePregnancyStatus.NOT_PREGNANT)) to GuidanceSelectionErrorCode.UNSUPPORTED_POPULATION,
            input(100.0, GuidanceContext.PRE_EXERCISE, automaticInsulinDoseRequested = true) to GuidanceSelectionErrorCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED
        )

        cases.forEach { (request, code) -> assertEquals(code, selector.select(request).requireUnsupported().code) }
    }

    @Test
    fun rejectsConditionMismatchesRatherThanSelectingNearbyGuidance() {
        val cases = listOf(
            input(70.0, GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT),
            input(context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, insulinOrSecretagogueUse = false, recoveryStatus = RecoveryStatus.GLUCOSE_RECOVERED),
            input(350.0, GuidanceContext.PRE_EXERCISE, ketoneStatus = KetoneStatus.NONE_OR_TRACE, exerciseIntensity = ExerciseIntensity.HIGH),
            input(150.0, GuidanceContext.PRE_EXERCISE, exerciseContextConfirmed = false)
        )
        cases.forEach { assertEquals(GuidanceSelectionErrorCode.NO_MATCHING_GUIDANCE, selector.select(it).requireUnsupported().code) }
    }

    @Test
    fun failsClosedWhenAnyMandatoryGuidanceIsMissingOrMalformed() {
        val missing = catalog.copy(
            contextualGuidance = catalog.contextualGuidance.copy(
                guidance = catalog.contextualGuidance.guidance.filterNot { it.guidanceId == "EXERCISE_AT_LEAST_350_NO_KETONES" }
            )
        )
        val malformed = catalog.replaceGuidance("HYPO_AWAKE_ORAL_GLUCOSE") { it.copy(approvedFacts = buildJsonObject { }) }
        val unknownCondition = catalog.replaceGuidance("EXERCISE_250_TO_350_STOP_FOR_KETONES") {
            it.copy(conditions = buildJsonObject {
                put("exerciseContext", "PRE_EXERCISE")
                put("ketoneStatus", "UNKNOWN_KETONE_STATUS")
            })
        }
        val injectedDose = catalog.replaceGuidance("EXERCISE_AT_LEAST_350_NO_KETONES") { guidance ->
            guidance.copy(approvedFacts = buildJsonObject {
                guidance.approvedFacts.forEach { (key, value) -> put(key, value) }
                put("automaticInsulinDoseUnits", 5)
            })
        }

        listOf(missing, malformed, unknownCondition, injectedDose).forEach { badCatalog ->
            val result = selectorFor(badCatalog).select(
                input(69.0, GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT)
            ).requireUnsupported()
            assertEquals(GuidanceSelectionErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
            assertEquals("reference.guidanceId", result.field)
        }
    }

    @Test
    fun failsClosedWhenApprovedFactsOrTraceabilityAreAltered() {
        val alteredFacts = catalog.replaceGuidance("HYPO_AWAKE_ORAL_GLUCOSE") { guidance ->
            guidance.copy(approvedFacts = buildJsonObject {
                guidance.approvedFacts.forEach { (key, value) -> put(key, value) }
                put("recheckMinutes", 10)
            })
        }
        val alteredPopulation = catalog.replaceGuidance("HYPO_AWAKE_ORAL_GLUCOSE") { guidance ->
            guidance.copy(population = guidance.population.copy(riskGroup = RiskGroup.HIGH_HYPOGLYCEMIA_RISK))
        }
        val alteredEvidence = catalog.replaceGuidance("HYPO_AWAKE_ORAL_GLUCOSE") { guidance ->
            guidance.copy(evidenceIds = listOf("KDA2025-5-2-RECURRENCE"))
        }
        val alteredLocation = catalog.replaceGuidance("HYPO_AWAKE_ORAL_GLUCOSE") { guidance ->
            guidance.copy(sourceLocation = guidance.sourceLocation.copy(pdfPage = 47))
        }
        val nonPrimitiveCondition = catalog.replaceGuidance("EXERCISE_250_TO_350_STOP_FOR_KETONES") { guidance ->
            guidance.copy(conditions = buildJsonObject {
                put("exerciseContext", "PRE_EXERCISE")
                put("ketoneStatus", buildJsonObject { })
            })
        }

        listOf(alteredFacts, alteredPopulation, alteredEvidence, alteredLocation, nonPrimitiveCondition).forEach { badCatalog ->
            val result = selectorFor(badCatalog).select(
                input(69.0, GuidanceContext.HYPOGLYCEMIA_MANAGEMENT, consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT)
            ).requireUnsupported()
            assertEquals(GuidanceSelectionErrorCode.REFERENCE_INTEGRITY_FAILURE, result.code)
        }
    }

    private fun input(
        value: Double? = null,
        context: GuidanceContext,
        consciousnessStatus: ConsciousnessStatus? = null,
        insulinOrSecretagogueUse: Boolean? = null,
        recoveryStatus: RecoveryStatus? = null,
        insulinUse: Boolean? = null,
        highHypoglycemiaRisk: Boolean? = null,
        ketoneStatus: KetoneStatus? = null,
        exerciseIntensity: ExerciseIntensity? = null,
        exerciseDurationMinutes: Int? = null,
        exerciseType: ExerciseType? = null,
        insulinActionStatus: InsulinActionStatus? = null,
        exerciseContextConfirmed: Boolean? = null,
        automaticInsulinDoseRequested: Boolean = false,
        unit: String = "mg/dL",
        domain: GuidanceMeasurementDomain = GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
        population: GuidancePopulation = GuidancePopulation(
            ageGroup = AgeGroup.ADULT,
            diagnosis = GuidanceDiagnosis.DIAGNOSED_DIABETES,
            pregnancyStatus = GuidancePregnancyStatus.NOT_PREGNANT
        )
    ) = ContextualGuidanceInput(
        glucoseValue = value,
        unit = unit,
        measurementDomain = domain,
        context = context,
        population = population,
        consciousnessStatus = consciousnessStatus,
        insulinOrSecretagogueUse = insulinOrSecretagogueUse,
        recoveryStatus = recoveryStatus,
        insulinUse = insulinUse,
        highHypoglycemiaRisk = highHypoglycemiaRisk,
        ketoneStatus = ketoneStatus,
        exerciseIntensity = exerciseIntensity,
        exerciseDurationMinutes = exerciseDurationMinutes,
        exerciseType = exerciseType,
        insulinActionStatus = insulinActionStatus,
        exerciseContextConfirmed = exerciseContextConfirmed,
        automaticInsulinDoseRequested = automaticInsulinDoseRequested
    )

    private fun loadCatalog() = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()

    private fun selectorFor(catalog: ReferenceCatalog) = ContextualGuidanceSelector(
        repository = ContextualGuidanceRepository(catalog),
        catalog = catalog
    )

    private fun GuidanceSelectionResult.requireSelected(): GuidanceSelectionResult.Selected =
        this as GuidanceSelectionResult.Selected

    private fun GuidanceSelectionResult.requireInputRequired(): GuidanceSelectionResult.InputRequired =
        this as GuidanceSelectionResult.InputRequired

    private fun GuidanceSelectionResult.requireUnsupported(): GuidanceSelectionResult.Unsupported =
        this as GuidanceSelectionResult.Unsupported

    private fun ReferenceCatalog.replaceGuidance(
        guidanceId: String,
        transform: (com.example.data.clinical.reference.common.ContextualGuidance) -> com.example.data.clinical.reference.common.ContextualGuidance
    ) = copy(
        contextualGuidance = contextualGuidance.copy(
            guidance = contextualGuidance.guidance.map { if (it.guidanceId == guidanceId) transform(it) else it }
        )
    )
}
