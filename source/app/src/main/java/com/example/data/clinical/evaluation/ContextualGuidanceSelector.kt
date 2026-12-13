package com.example.data.clinical.evaluation

import com.example.data.clinical.reference.common.ContextualGuidance
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.Diagnosis
import com.example.data.clinical.reference.common.GuidanceType
import com.example.data.clinical.reference.common.NumericRange
import com.example.data.clinical.reference.common.Population
import com.example.data.clinical.reference.common.PregnancyStatus
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceCatalogIntegrityException
import com.example.data.clinical.reference.common.ReferenceIntegrityValidator
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.common.RiskGroup
import com.example.data.clinical.reference.common.SourceLocation
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class ContextualGuidanceSelector(
    private val repository: ContextualGuidanceRepository,
    private val catalog: ReferenceCatalog
) {
    fun select(input: ContextualGuidanceInput): GuidanceSelectionResult {
        val allGuidance = loadMandatoryGuidance() ?: return referenceFailure()
        validate(input)?.let { return it }
        if (input.context == GuidanceContext.PRE_EXERCISE) return selectExercise(input, allGuidance)
        val missingInputs = hypoglycemiaGuidance
            .filter { id -> input.triggersHypoglycemiaGuidance(id, allGuidance.getValue(id)) }
            .flatMap { id -> allGuidance.getValue(id).requiredInputs.filter(input::isMissing) }
            .distinct()
        if (missingInputs.isNotEmpty()) return GuidanceSelectionResult.InputRequired(missingInputs)
        if (input.context != GuidanceContext.HYPOGLYCEMIA_MANAGEMENT) return unsupported()
        val selectedGuidance = hypoglycemiaGuidance
            .map(allGuidance::getValue)
            .filter { it.matches(input) }
        return if (selectedGuidance.isEmpty()) unsupported() else selected(selectedGuidance)
    }

    private fun validate(input: ContextualGuidanceInput): GuidanceSelectionResult.Unsupported? {
        if (input.glucoseValue != null && (!input.glucoseValue.isFinite() || input.glucoseValue < 0.0)) {
            return rejection(GuidanceSelectionErrorCode.INVALID_INPUT, "glucoseValue", "혈당값은 0 이상의 유한한 수여야 합니다.")
        }
        if (input.context == GuidanceContext.PRE_EXERCISE && input.glucoseValue == null) {
            return rejection(GuidanceSelectionErrorCode.INVALID_INPUT, "glucoseValue", "운동 전 지침에는 혈당값이 필요합니다.")
        }
        if (input.exerciseDurationMinutes != null && input.exerciseDurationMinutes <= 0) {
            return rejection(GuidanceSelectionErrorCode.INVALID_INPUT, "exerciseDurationMinutes", "운동 시간은 양수여야 합니다.")
        }
        if (input.unit != "mg/dL") return rejection(GuidanceSelectionErrorCode.UNIT_MISMATCH, "unit", "지원 단위는 mg/dL입니다.")
        if (input.measurementDomain != GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE) {
            return rejection(GuidanceSelectionErrorCode.UNSUPPORTED_MEASUREMENT_DOMAIN, "measurementDomain", "자가혈당계 측정값만 지원합니다.")
        }
        if (input.population.ageGroup != com.example.data.clinical.reference.common.AgeGroup.ADULT ||
            input.population.diagnosis != GuidanceDiagnosis.DIAGNOSED_DIABETES ||
            input.population.pregnancyStatus != GuidancePregnancyStatus.NOT_PREGNANT
        ) return rejection(GuidanceSelectionErrorCode.UNSUPPORTED_POPULATION, "population", "현재 계약은 비임신 성인 당뇨병 환자만 지원합니다.")
        if (input.context == GuidanceContext.UNSUPPORTED) {
            return rejection(GuidanceSelectionErrorCode.UNSUPPORTED_CONTEXT, "context", "지원하지 않는 행동 지침 상황입니다.")
        }
        if (input.automaticInsulinDoseRequested) {
            return rejection(GuidanceSelectionErrorCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED, "automaticInsulinDoseRequested", "인슐린 용량을 자동 계산하거나 권고하지 않습니다.")
        }
        return null
    }

    private fun selectExercise(
        input: ContextualGuidanceInput,
        allGuidance: Map<String, ContextualGuidance>
    ): GuidanceSelectionResult {
        val value = input.glucoseValue ?: return GuidanceSelectionResult.InputRequired(emptyList())
        val candidates = exerciseGuidance.map(allGuidance::getValue)
            .filter { it.glucoseThreshold?.contains(value) == true }
        if (candidates.isEmpty()) return unsupported()

        if (candidates.any { RequiredInput.KETONE_STATUS in it.requiredInputs } && input.ketoneStatus == null) {
            return GuidanceSelectionResult.InputRequired(listOf(RequiredInput.KETONE_STATUS))
        }
        val guidance = candidates.firstOrNull { it.conditionsMatch(input) } ?: return unsupported()
        val missing = guidance.requiredInputs.filter { input.isMissing(it) }
        if (missing.isNotEmpty()) return GuidanceSelectionResult.InputRequired(missing)
        if (RequiredInput.EXERCISE_CONTEXT_CONFIRMED in guidance.requiredInputs && input.exerciseContextConfirmed != true) {
            return unsupported()
        }
        return selected(guidance)
    }

    private fun loadMandatoryGuidance(): Map<String, ContextualGuidance>? {
        try {
            ReferenceIntegrityValidator.validate(catalog)
        } catch (_: ReferenceCatalogIntegrityException) {
            return null
        }
        return mandatoryGuidance.associateWith { id ->
            when (val found = repository.findGuidance(id)) {
                is ReferenceLookupResult.Found -> found.value.takeIf { it.matchesApprovedContract() } ?: return null
                else -> return null
            }
        }
    }

    private fun selected(guidance: ContextualGuidance) = selected(listOf(guidance))

    private fun selected(guidance: List<ContextualGuidance>) = GuidanceSelectionResult.Selected(
        guidanceIds = guidance.map(ContextualGuidance::guidanceId),
        appliedGuidance = guidance.map {
            AppliedContextualGuidance(
                it.guidanceId,
                it.approvedFacts,
                it.sourceIds,
                it.sourceLocation,
                AppliedGuidanceCriterion(it.conditions, it.glucoseThreshold)
            )
        },
        sourceIds = guidance.flatMap(ContextualGuidance::sourceIds).distinct()
    )

    private fun unsupported() = GuidanceSelectionResult.Unsupported(
        GuidanceSelectionErrorCode.NO_MATCHING_GUIDANCE,
        "conditions",
        "입력 조건에 적용할 수 있는 승인된 행동 지침이 없습니다."
    )

    private fun referenceFailure() = GuidanceSelectionResult.Unsupported(
        GuidanceSelectionErrorCode.REFERENCE_INTEGRITY_FAILURE,
        "reference.guidanceId",
        "승인된 행동 지침을 확인할 수 없습니다."
    )

    private fun rejection(code: GuidanceSelectionErrorCode, field: String, message: String) =
        GuidanceSelectionResult.Unsupported(code, field, message)

    private companion object {
        const val HYPO_AWAKE = "HYPO_AWAKE_ORAL_GLUCOSE"
        const val HYPO_RECURRENCE = "HYPO_RECURRENCE_FOLLOW_UP"
        const val HYPO_GLUCAGON = "HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS"
        val hypoglycemiaGuidance = listOf(HYPO_AWAKE, HYPO_RECURRENCE, HYPO_GLUCAGON)
        val exerciseGuidance = listOf(
            "EXERCISE_BELOW_90_CARBOHYDRATE",
            "EXERCISE_90_TO_150_CARBOHYDRATE",
            "EXERCISE_150_TO_250_DELAY_CARBOHYDRATE",
            "EXERCISE_250_TO_350_STOP_FOR_KETONES",
            "EXERCISE_250_TO_350_NO_KETONES",
            "EXERCISE_AT_LEAST_350_STOP_FOR_KETONES",
            "EXERCISE_AT_LEAST_350_NO_KETONES"
        )
        val mandatoryGuidance = hypoglycemiaGuidance + exerciseGuidance
    }
}

private fun ContextualGuidance.matchesApprovedContract(): Boolean {
    val contract = approvedGuidanceContracts[guidanceId] ?: return false
    return guidanceType == contract.type &&
        requiredInputs == contract.requiredInputs &&
        conditions.primitiveContentsOrNull() == contract.conditions &&
        glucoseThreshold == contract.threshold &&
        approvedFacts == contract.approvedFacts &&
        population == contract.population &&
        sourceIds == contract.sourceIds &&
        evidenceIds == contract.evidenceIds &&
        sourceLocation == contract.sourceLocation &&
        !approvedFacts.containsDoseClaim()
}

private fun JsonObject.primitiveContentsOrNull(): Map<String, String>? {
    val result = linkedMapOf<String, String>()
    forEach { (key, value) ->
        val primitive = value as? JsonPrimitive ?: return null
        result[key] = primitive.content
    }
    return result
}

private fun JsonElement.containsDoseClaim(): Boolean = when (this) {
    is JsonObject -> entries.any { (key, value) -> key.contains("dose", ignoreCase = true) || value.containsDoseClaim() }
    is JsonArray -> any { it.containsDoseClaim() }
    else -> false
}

private data class GuidanceContract(
    val type: GuidanceType,
    val requiredInputs: List<RequiredInput>,
    val conditions: Map<String, String>,
    val threshold: NumericRange?,
    val approvedFacts: JsonObject,
    val population: Population,
    val evidenceIds: List<String>,
    val sourceLocation: SourceLocation,
    val sourceIds: List<String> = KDA_SOURCE_IDS
)

private val KDA_SOURCE_IDS = listOf("KDA2025-FULL-V9")
private val GENERAL_GUIDANCE_POPULATION = Population(
    AgeGroup.AGE_UNSPECIFIED,
    Diagnosis.DIAGNOSED_DIABETES,
    PregnancyStatus.PREGNANCY_STATUS_UNSPECIFIED,
    RiskGroup.GENERAL
)
private val HIGH_RISK_GUIDANCE_POPULATION = GENERAL_GUIDANCE_POPULATION.copy(riskGroup = RiskGroup.HIGH_HYPOGLYCEMIA_RISK)
private val HYPOGLYCEMIA_SOURCE_LOCATION = SourceLocation(46, 90, section = "5-2. 저혈당관리, 권고 2-1")
private val EXERCISE_SOURCE_LOCATION = SourceLocation(60, 118, table = "표 5-4.1 운동 전 혈당수준에 따른 대처")

private fun approvedFacts(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

private val approvedGuidanceContracts = mapOf(
    "HYPO_AWAKE_ORAL_GLUCOSE" to GuidanceContract(
        GuidanceType.HYPOGLYCEMIA_MANAGEMENT,
        listOf(RequiredInput.CONSCIOUSNESS_STATUS),
        mapOf("consciousnessStatus" to "AWAKE_AND_CAN_SELF_TREAT"),
        NumericRange(null, false, 70.0, false),
        approvedFacts("""{"oralGlucoseGrams":{"min":15,"minInclusive":true,"max":20,"maxInclusive":true},"recheckMinutes":15,"repeatIfNotRecovered":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-2-AWAKE-HYPO"),
        HYPOGLYCEMIA_SOURCE_LOCATION
    ),
    "HYPO_RECURRENCE_FOLLOW_UP" to GuidanceContract(
        GuidanceType.HYPOGLYCEMIA_MANAGEMENT,
        listOf(RequiredInput.INSULIN_OR_SECRETAGOGUE_USE, RequiredInput.RECOVERY_STATUS),
        mapOf("insulinOrSecretagogueUse" to "true", "recoveryStatus" to "GLUCOSE_RECOVERED"),
        null,
        approvedFacts("""{"periodicSelfMonitoring":true,"mealOrSnackIfNeeded":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-2-RECURRENCE"),
        HYPOGLYCEMIA_SOURCE_LOCATION.copy(section = "5-2. 저혈당관리, 권고 2-3")
    ),
    "HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS" to GuidanceContract(
        GuidanceType.HYPOGLYCEMIA_MANAGEMENT,
        listOf(RequiredInput.INSULIN_USE, RequiredInput.HIGH_HYPOGLYCEMIA_RISK),
        mapOf("insulinUse" to "true", "highHypoglycemiaRisk" to "true"),
        null,
        approvedFacts("""{"prescriptionAndCaregiverTrainingRequired":true}"""),
        HIGH_RISK_GUIDANCE_POPULATION,
        listOf("KDA2025-5-2-GLUCAGON"),
        HYPOGLYCEMIA_SOURCE_LOCATION.copy(section = "5-2. 저혈당관리, 권고 3")
    ),
    "EXERCISE_BELOW_90_CARBOHYDRATE" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.EXERCISE_DURATION, RequiredInput.EXERCISE_INTENSITY, RequiredInput.INSULIN_ACTION_STATUS),
        mapOf("exerciseContext" to "PRE_EXERCISE"),
        NumericRange(null, false, 90.0, false),
        approvedFacts("""{"rapidCarbohydrateGrams":{"min":15,"minInclusive":true,"max":30,"maxInclusive":true},"prolongedModerateExerciseNeedsAdditionalCarbohydrate":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_90_TO_150_CARBOHYDRATE" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.EXERCISE_DURATION, RequiredInput.EXERCISE_TYPE, RequiredInput.INSULIN_ACTION_STATUS),
        mapOf("exerciseContext" to "PRE_EXERCISE"),
        NumericRange(90.0, true, 150.0, false),
        approvedFacts("""{"carbohydrateAtExerciseStart":true,"dependsOnExerciseAndInsulinAction":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_150_TO_250_DELAY_CARBOHYDRATE" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.EXERCISE_CONTEXT_CONFIRMED),
        mapOf("exerciseContext" to "PRE_EXERCISE"),
        NumericRange(150.0, true, 250.0, false),
        approvedFacts("""{"delayCarbohydrateUntilGlucoseBelow":150}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_250_TO_350_STOP_FOR_KETONES" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.KETONE_STATUS),
        mapOf("exerciseContext" to "PRE_EXERCISE", "ketoneStatus" to "MODERATE_OR_LARGE"),
        NumericRange(250.0, true, 350.0, false),
        approvedFacts("""{"stopExercise":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_250_TO_350_NO_KETONES" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.KETONE_STATUS, RequiredInput.EXERCISE_INTENSITY),
        mapOf("exerciseContext" to "PRE_EXERCISE", "ketoneStatus" to "NONE_OR_TRACE", "exerciseIntensity" to "HIGH"),
        NumericRange(250.0, true, 350.0, false),
        approvedFacts("""{"deferHighIntensityUntilGlucoseBelow":250,"lowToModerateIntensityOnly":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_AT_LEAST_350_STOP_FOR_KETONES" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.KETONE_STATUS),
        mapOf("exerciseContext" to "PRE_EXERCISE", "ketoneStatus" to "MODERATE_OR_LARGE"),
        NumericRange(350.0, true, null, false),
        approvedFacts("""{"stopExercise":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    ),
    "EXERCISE_AT_LEAST_350_NO_KETONES" to GuidanceContract(
        GuidanceType.PRE_EXERCISE,
        listOf(RequiredInput.KETONE_STATUS, RequiredInput.EXERCISE_INTENSITY),
        mapOf("exerciseContext" to "PRE_EXERCISE", "ketoneStatus" to "NONE_OR_TRACE", "exerciseIntensity" to "LOW_OR_MODERATE"),
        NumericRange(350.0, true, null, false),
        approvedFacts("""{"lowToModerateIntensityOnly":true,"clinicianReviewRequiredForInsulinAdjustment":true}"""),
        GENERAL_GUIDANCE_POPULATION,
        listOf("KDA2025-5-4-EXERCISE-TABLE"),
        EXERCISE_SOURCE_LOCATION
    )
)

private fun com.example.data.clinical.reference.common.NumericRange.contains(value: Double): Boolean =
    (min == null || if (minInclusive) value >= min else value > min) &&
        (max == null || if (maxInclusive) value <= max else value < max)

private fun ContextualGuidance.matches(input: ContextualGuidanceInput): Boolean {
    val threshold = glucoseThreshold
    return (threshold == null || input.glucoseValue?.let(threshold::contains) == true) && conditionsMatch(input)
}

private fun ContextualGuidance.conditionsMatch(input: ContextualGuidanceInput): Boolean = conditions.all { (key, value) ->
    val primitive = value as? JsonPrimitive ?: return@all false
    val allowMissingExerciseInput = guidanceType == GuidanceType.PRE_EXERCISE
    when (key) {
        "exerciseContext" -> primitive.contentOrNull == "PRE_EXERCISE"
        "ketoneStatus" -> (allowMissingExerciseInput && input.ketoneStatus == null) || primitive.contentOrNull == input.ketoneStatus?.name
        "exerciseIntensity" -> (allowMissingExerciseInput && input.exerciseIntensity == null) || primitive.contentOrNull == input.exerciseIntensity?.name
        "consciousnessStatus" -> primitive.contentOrNull == input.consciousnessStatus?.name
        "insulinOrSecretagogueUse" -> primitive.content.toBooleanStrictOrNull() == input.insulinOrSecretagogueUse
        "recoveryStatus" -> primitive.contentOrNull == input.recoveryStatus?.name
        "insulinUse" -> primitive.content.toBooleanStrictOrNull() == input.insulinUse
        "highHypoglycemiaRisk" -> primitive.content.toBooleanStrictOrNull() == input.highHypoglycemiaRisk
        else -> false
    }
}

private fun ContextualGuidanceInput.isMissing(required: RequiredInput): Boolean = when (required) {
    RequiredInput.EXERCISE_DURATION -> exerciseDurationMinutes == null
    RequiredInput.EXERCISE_INTENSITY -> exerciseIntensity == null
    RequiredInput.INSULIN_ACTION_STATUS -> insulinActionStatus == null
    RequiredInput.EXERCISE_TYPE -> exerciseType == null
    RequiredInput.EXERCISE_CONTEXT_CONFIRMED -> exerciseContextConfirmed == null
    RequiredInput.KETONE_STATUS -> ketoneStatus == null
    RequiredInput.CONSCIOUSNESS_STATUS -> consciousnessStatus == null
    RequiredInput.INSULIN_OR_SECRETAGOGUE_USE -> insulinOrSecretagogueUse == null
    RequiredInput.RECOVERY_STATUS -> recoveryStatus == null
    RequiredInput.INSULIN_USE -> insulinUse == null
    RequiredInput.HIGH_HYPOGLYCEMIA_RISK -> highHypoglycemiaRisk == null
}

private fun ContextualGuidanceInput.triggersHypoglycemiaGuidance(
    guidanceId: String,
    guidance: ContextualGuidance
): Boolean = when (guidanceId) {
    "HYPO_AWAKE_ORAL_GLUCOSE" ->
        glucoseValue?.let { guidance.glucoseThreshold?.contains(it) } == true &&
            (consciousnessStatus == null || consciousnessStatus == ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT)
    "HYPO_RECURRENCE_FOLLOW_UP" ->
        (insulinOrSecretagogueUse != null || recoveryStatus != null) &&
            (insulinOrSecretagogueUse == null || insulinOrSecretagogueUse) &&
            (recoveryStatus == null || recoveryStatus == RecoveryStatus.GLUCOSE_RECOVERED)
    "HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS" ->
        (insulinUse != null || highHypoglycemiaRisk != null) &&
            (insulinUse == null || insulinUse) &&
            (highHypoglycemiaRisk == null || highHypoglycemiaRisk)
    else -> false
}
