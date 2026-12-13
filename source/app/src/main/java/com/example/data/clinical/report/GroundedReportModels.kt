package com.example.data.clinical.report

import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.common.SourceLocation
import java.math.BigDecimal
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
enum class MedicalNumericSemanticType {
    MEASURED_GLUCOSE,
    TARGET_RANGE_MIN,
    TARGET_RANGE_MAX,
    SAFETY_RANGE_MIN,
    SAFETY_RANGE_MAX,
    GUIDANCE_THRESHOLD_MIN,
    GUIDANCE_THRESHOLD_MAX,
    GUIDANCE_FACT
}

@Serializable
enum class NumericClaimOwnerType { MEASUREMENT, RULE, GUIDANCE }

@Serializable
data class GroundedNumericClaim(
    val claimId: String,
    val value: String,
    val unit: String,
    val semanticType: MedicalNumericSemanticType,
    val ownerType: NumericClaimOwnerType,
    val ownerId: String,
    val sourceIds: List<String>,
    val factPath: String
) {
    init {
        requireCanonicalDecimal(value, "Numeric claim value")
        require(claimId.isNotBlank()) { "Numeric claims require a claim ID." }
        require(unit.isNotBlank()) { "Numeric claims require a unit." }
        require(ownerId.isNotBlank()) { "Numeric claims require an owner ID." }
        require(sourceIds.isNotEmpty() && sourceIds.all { it.isNotBlank() }) {
            "Numeric claims require non-blank source IDs."
        }
        require(factPath.isNotBlank()) { "Numeric claims require a fact path." }
    }
}

@Serializable
data class GroundedPopulation(
    val ageGroup: String,
    val diagnosis: String,
    val pregnancyStatus: String
)

@Serializable
data class GroundedMeasurement(
    val value: String,
    val unit: String,
    val domain: String,
    val measurementContext: SelfMonitoringMeasurementContext,
    val population: GroundedPopulation
) {
    init {
        requireCanonicalDecimal(value, "Measurement value")
    }
}

@Serializable
data class GroundedNumericRange(
    val min: String?,
    val minInclusive: Boolean,
    val max: String?,
    val maxInclusive: Boolean
) {
    init {
        min?.let { requireCanonicalDecimal(it, "Range minimum") }
        max?.let { requireCanonicalDecimal(it, "Range maximum") }
    }
}

@Serializable
data class GroundedClinicalCriterion(
    val ruleId: String,
    val min: String?,
    val minInclusive: Boolean,
    val max: String?,
    val maxInclusive: Boolean,
    val unit: String,
    val sourceIds: List<String>
) {
    init {
        min?.let { requireCanonicalDecimal(it, "Criterion minimum") }
        max?.let { requireCanonicalDecimal(it, "Criterion maximum") }
        require(ruleId.isNotBlank()) { "Clinical criteria require a rule ID." }
        require(unit.isNotBlank()) { "Clinical criteria require a unit." }
        require(sourceIds.isNotEmpty() && sourceIds.all { it.isNotBlank() }) {
            "Clinical criteria require non-blank source IDs."
        }
    }
}

@Serializable
data class GroundedSelfMonitoringEvaluation(
    val targetComparison: TargetComparison,
    val safetyAssessment: SafetyAssessment,
    val targetRuleId: String?,
    val safetyRuleId: String?,
    val sourceIds: List<String>,
    val individualizationCaution: String,
    val targetCriterion: GroundedClinicalCriterion?,
    val safetyCriteria: List<GroundedClinicalCriterion>
)

@Serializable
data class GroundedGuidanceCriterion(
    val conditions: JsonObject,
    val glucoseThreshold: GroundedNumericRange?
)

@Serializable
data class GroundedAppliedGuidance(
    val guidanceId: String,
    val approvedFacts: JsonObject,
    val sourceIds: List<String>,
    val sourceLocation: SourceLocation,
    val criterion: GroundedGuidanceCriterion
) {
    init {
        require(guidanceId.isNotBlank()) { "Applied guidance requires a guidance ID." }
        require(sourceIds.isNotEmpty() && sourceIds.all { it.isNotBlank() }) {
            "Applied guidance requires non-blank source IDs."
        }
        require(sourceLocation.pdfPage >= 1) { "Applied guidance PDF pages must be positive." }
        require(sourceLocation.printedPage >= 1) { "Applied guidance printed pages must be positive." }
    }
}

@Serializable
data class GroundedClinicalContext(
    val contractVersion: String,
    val measurement: GroundedMeasurement,
    val evaluation: GroundedSelfMonitoringEvaluation,
    val guidance: List<GroundedAppliedGuidance>,
    val numericClaims: List<GroundedNumericClaim>,
    val sourceIds: List<String>,
    val sourceCitations: List<GroundedSourceCitation>
) {
    init {
        require(numericClaims.map { it.claimId }.distinct().size == numericClaims.size) {
            "Grounded numeric claim IDs must be unique."
        }
        require(numericClaims.map { it.factPath }.distinct().size == numericClaims.size) {
            "Grounded numeric claim fact paths must be unique."
        }
        require(guidance.map { it.guidanceId }.distinct().size == guidance.size) {
            "Grounded guidance IDs must be unique."
        }
        val criteria = listOfNotNull(evaluation.targetCriterion) + evaluation.safetyCriteria
        require(criteria.map { it.ruleId }.distinct().size == criteria.size) {
            "Grounded clinical criterion rule IDs must be unique."
        }
        require(evaluation.targetRuleId == evaluation.targetCriterion?.ruleId) {
            "The matched target rule must equal the grounded target criterion."
        }
        require(
            evaluation.safetyRuleId == null ||
                evaluation.safetyCriteria.any { it.ruleId == evaluation.safetyRuleId }
        ) {
            "The matched safety rule must reference a grounded safety criterion."
        }
        val expectedSourceIds = (
            evaluation.sourceIds +
                criteria.flatMap { it.sourceIds } +
                guidance.flatMap { it.sourceIds }
            ).distinct()
        require(sourceIds == expectedSourceIds) {
            "Grounded context source IDs must exactly match evaluation, criterion, and guidance sources."
        }
        require(sourceCitations.map { it.citationId }.distinct().size == sourceCitations.size) {
            "Grounded source citation IDs must be unique."
        }
        val expectedCitationOwners = buildList {
            evaluation.targetCriterion?.let { criterion ->
                criterion.sourceIds.forEach { sourceId -> add(Triple(CitationOwnerType.RULE, criterion.ruleId, sourceId)) }
            }
            evaluation.safetyCriteria.forEach { criterion ->
                criterion.sourceIds.forEach { sourceId -> add(Triple(CitationOwnerType.RULE, criterion.ruleId, sourceId)) }
            }
            guidance.forEach { item ->
                item.sourceIds.forEach { sourceId -> add(Triple(CitationOwnerType.GUIDANCE, item.guidanceId, sourceId)) }
            }
        }
        require(
            sourceCitations
                .map { Triple(it.ownerType, it.ownerId, it.sourceId) }
                .collapseAdjacentGroups() == expectedCitationOwners
        ) {
            "Grounded source citations must exactly follow target-rule, safety-rule, and guidance source order."
        }
        guidance.forEach { item ->
            sourceCitations.filter { it.ownerType == CitationOwnerType.GUIDANCE && it.ownerId == item.guidanceId }
                .forEach { citation ->
                    require(citation.location == item.sourceLocation) {
                        "Guidance citations must use the approved guidance source location."
                    }
                }
        }
        require(sourceCitations.map { it.sourceId }.distinct() == sourceIds) {
            "Grounded source citation first-use order must match context source IDs."
        }

        val expectedClaims = buildList {
            add(
                GroundedNumericClaim(
                    claimId = "measurement.SELF_MONITORING_INPUT",
                    value = measurement.value,
                    unit = measurement.unit,
                    semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
                    ownerType = NumericClaimOwnerType.MEASUREMENT,
                    ownerId = "SELF_MONITORING_INPUT",
                    sourceIds = listOf("USER_MEASUREMENT"),
                    factPath = "measurement.value"
                )
            )
            evaluation.targetCriterion?.let { addAll(it.expectedClaims(isSafety = false)) }
            evaluation.safetyCriteria.forEach { addAll(it.expectedClaims(isSafety = true)) }
            guidance.forEach { item ->
                item.criterion.glucoseThreshold?.min?.let { value ->
                    add(item.expectedThresholdClaim("min", value, MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MIN))
                }
                item.criterion.glucoseThreshold?.max?.let { value ->
                    add(item.expectedThresholdClaim("max", value, MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MAX))
                }
                canonicalNumericFacts(item.approvedFacts, "approvedFacts").forEach { (path, value) ->
                    add(
                        GroundedNumericClaim(
                            claimId = "guidance.${item.guidanceId}.$path",
                            value = value,
                            unit = groundedGuidanceFactUnit(path),
                            semanticType = MedicalNumericSemanticType.GUIDANCE_FACT,
                            ownerType = NumericClaimOwnerType.GUIDANCE,
                            ownerId = item.guidanceId,
                            sourceIds = item.sourceIds,
                            factPath = "guidance[${item.guidanceId}].$path"
                        )
                    )
                }
            }
        }
        require(expectedClaims.size == numericClaims.size && expectedClaims.toSet() == numericClaims.toSet()) {
            "Grounded numeric claims must exactly match every exposed measurement, rule, and guidance number."
        }
    }
}

@Serializable
data class GroundedReportRequest(
    val context: GroundedClinicalContext,
    val responseSchemaId: String,
    val locale: String
)

@Serializable
enum class ReportBodyField { TITLE, SUMMARY, INTERPRETATION, ACTION_ITEM }

@Serializable
data class ReportedNumericClaim(
    val occurrenceId: String,
    val approvedClaimId: String,
    val bodyField: ReportBodyField,
    val actionItemIndex: Int?,
    val occurrenceIndex: Int,
    val value: String,
    val unit: String,
    val semanticType: MedicalNumericSemanticType,
    val ownerType: NumericClaimOwnerType,
    val ownerId: String,
    val sourceIds: List<String>
) {
    init {
        requireCanonicalDecimal(value, "Reported numeric claim value")
        require(occurrenceId.isNotBlank()) { "Reported numeric claims require an occurrence ID." }
        require(approvedClaimId.isNotBlank()) { "Reported numeric claims require an approved claim ID." }
        require(occurrenceIndex >= 0) { "Occurrence indexes must be non-negative." }
        require((bodyField == ReportBodyField.ACTION_ITEM) == (actionItemIndex != null)) {
            "Only action-item claims require an action item index."
        }
        require(actionItemIndex == null || actionItemIndex >= 0) { "Action item indexes must be non-negative." }
        require(unit.isNotBlank()) { "Reported numeric claims require a unit." }
        require(ownerId.isNotBlank()) { "Reported numeric claims require an owner ID." }
        require(sourceIds.isNotEmpty() && sourceIds.all { it.isNotBlank() }) {
            "Reported numeric claims require non-blank source IDs."
        }
    }
}

@Serializable
data class GeminiStructuredReport(
    val title: String,
    val summary: String,
    val interpretation: String,
    val actionItems: List<String>,
    val numericClaims: List<ReportedNumericClaim>,
    val clinicalAssertions: GeminiClinicalAssertions
)

@Serializable
data class ValidatedClinicalReport(
    val safeToDisplay: Boolean,
    val report: GeminiStructuredReport?,
    val sourceIds: List<String>,
    val violations: List<GroundingViolation>
) {
    init {
        if (safeToDisplay) {
            require(report != null) { "A display-safe report requires validated display content." }
            require(violations.isEmpty()) { "A display-safe report cannot contain grounding violations." }
        } else {
            require(report == null) { "A blocked report cannot retain Gemini display content." }
            require(violations.isNotEmpty()) { "A blocked report requires at least one grounding violation." }
        }
    }
}

@Serializable
enum class GroundingReasonCode {
    INVALID_INPUT,
    UNIT_MISMATCH,
    UNSUPPORTED_MEASUREMENT_DOMAIN,
    UNSUPPORTED_MEASUREMENT_CONTEXT,
    UNSUPPORTED_CONTEXT,
    UNSUPPORTED_POPULATION,
    MISSING_REQUIRED_INPUT,
    NO_MATCHING_RULE,
    NO_MATCHING_GUIDANCE,
    AUTOMATIC_INSULIN_DOSE_PROHIBITED,
    REFERENCE_INTEGRITY_FAILURE,
    INACTIVE_DATASET_ACCESS
}

@Serializable
@OptIn(ExperimentalSerializationApi::class)
@JsonClassDiscriminator("state")
sealed interface ClinicalGroundingResult {
    @Serializable
    @SerialName("ready")
    data class Ready(
        val context: GroundedClinicalContext,
        val request: GroundedReportRequest
    ) : ClinicalGroundingResult {
        init {
            require(request.context == context) {
                "The prepared request context must equal the validation context."
            }
        }
    }

    @Serializable
    @SerialName("input_required")
    data class InputRequired(
        val missingInputs: List<RequiredInput>,
        val reasonCode: GroundingReasonCode
    ) : ClinicalGroundingResult

    @Serializable
    @SerialName("unsupported")
    data class Unsupported(val reasonCode: GroundingReasonCode) : ClinicalGroundingResult

    @Serializable
    @SerialName("blocked")
    data class Blocked(val violations: List<GroundingViolation>) : ClinicalGroundingResult
}

private fun requireCanonicalDecimal(value: String, field: String) {
    val canonical = runCatching { BigDecimal(value).stripTrailingZeros().toPlainString() }.getOrNull()
    require(canonical == value) { "$field must use a canonical decimal string." }
}

private fun GroundedClinicalCriterion.expectedClaims(isSafety: Boolean): List<GroundedNumericClaim> = buildList {
    min?.let { value ->
        add(
            expectedRuleClaim(
                boundary = "min",
                value = value,
                semanticType = if (isSafety) {
                    MedicalNumericSemanticType.SAFETY_RANGE_MIN
                } else {
                    MedicalNumericSemanticType.TARGET_RANGE_MIN
                }
            )
        )
    }
    max?.let { value ->
        add(
            expectedRuleClaim(
                boundary = "max",
                value = value,
                semanticType = if (isSafety) {
                    MedicalNumericSemanticType.SAFETY_RANGE_MAX
                } else {
                    MedicalNumericSemanticType.TARGET_RANGE_MAX
                }
            )
        )
    }
}

private fun GroundedClinicalCriterion.expectedRuleClaim(
    boundary: String,
    value: String,
    semanticType: MedicalNumericSemanticType
) = GroundedNumericClaim(
    claimId = "rule.$ruleId.$boundary",
    value = value,
    unit = unit,
    semanticType = semanticType,
    ownerType = NumericClaimOwnerType.RULE,
    ownerId = ruleId,
    sourceIds = sourceIds,
    factPath = "evaluation.criteria[$ruleId].$boundary"
)

private fun GroundedAppliedGuidance.expectedThresholdClaim(
    boundary: String,
    value: String,
    semanticType: MedicalNumericSemanticType
) = GroundedNumericClaim(
    claimId = "guidance.$guidanceId.threshold.$boundary",
    value = value,
    unit = "mg/dL",
    semanticType = semanticType,
    ownerType = NumericClaimOwnerType.GUIDANCE,
    ownerId = guidanceId,
    sourceIds = sourceIds,
    factPath = "guidance[$guidanceId].criterion.glucoseThreshold.$boundary"
)

private fun canonicalNumericFacts(element: JsonElement, path: String): List<Pair<String, String>> = when (element) {
    is JsonObject -> element.flatMap { (key, value) -> canonicalNumericFacts(value, "$path.$key") }
    is JsonArray -> element.flatMapIndexed { index, value -> canonicalNumericFacts(value, "$path[$index]") }
    is JsonPrimitive -> if (element.isString && isCanonicalDecimal(element.content)) {
        listOf(path to element.content)
    } else {
        emptyList()
    }
}

private fun isCanonicalDecimal(value: String): Boolean = runCatching {
    BigDecimal(value).stripTrailingZeros().toPlainString() == value
}.getOrDefault(false)

private fun groundedGuidanceFactUnit(path: String): String = when {
    path.startsWith("approvedFacts.oralGlucoseGrams.") -> "g"
    path.startsWith("approvedFacts.rapidCarbohydrateGrams.") -> "g"
    path == "approvedFacts.recheckMinutes" -> "min"
    path.endsWith("GlucoseBelow") -> "mg/dL"
    else -> error("Unsupported numeric guidance fact: $path")
}

private fun <T> List<T>.collapseAdjacentGroups(): List<T> = filterIndexed { index, value ->
    index == 0 || this[index - 1] != value
}
