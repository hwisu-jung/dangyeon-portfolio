package com.example.data.clinical.report

import com.example.data.clinical.evaluation.AppliedClinicalCriterion
import com.example.data.clinical.evaluation.AppliedContextualGuidance
import com.example.data.clinical.evaluation.AppliedGuidanceCriterion
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.SelfMonitoringEvaluation
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import java.math.BigDecimal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class GroundedReportRequestAssemblyException(
    val reasonCode: GroundingReasonCode,
    val field: String,
    message: String
) : IllegalArgumentException(message)

class GroundedReportRequestFactory(
    private val guidanceRepository: ContextualGuidanceRepository
) {
    fun create(
        measurement: SelfMonitoringMeasurementInput,
        evaluation: SelfMonitoringEvaluation,
        ruleCitations: List<GroundedSourceCitation>,
        guidance: GuidanceSelectionResult.Selected? = null
    ): GroundedReportRequest {
        if (measurement.unit != evaluation.unit) {
            throw GroundedReportRequestAssemblyException(
                GroundingReasonCode.UNIT_MISMATCH,
                "measurement.unit",
                "Measurement and evaluation units must match."
            )
        }
        if (ruleCitations.any { it.ownerType != CitationOwnerType.RULE }) {
            assemblyFailure("ruleCitations.ownerType", "Request factory accepts rule citations only.")
        }
        val expectedRuleCitationOwners = buildList {
            evaluation.targetCriterion?.let { criterion ->
                criterion.sourceIds.forEach { sourceId -> add(criterion.ruleId to sourceId) }
            }
            evaluation.safetyCriteria.forEach { criterion ->
                criterion.sourceIds.forEach { sourceId -> add(criterion.ruleId to sourceId) }
            }
        }
        if (ruleCitations
                .map { it.ownerId to it.sourceId }
                .collapseAdjacentGroups() != expectedRuleCitationOwners
        ) {
            assemblyFailure(
                "ruleCitations",
                "Rule citations must exactly follow target-rule and safety-rule source order."
            )
        }
        if (ruleCitations.map { it.citationId }.distinct().size != ruleCitations.size) {
            assemblyFailure("ruleCitations.citationId", "Rule citation IDs must be unique.")
        }
        val verifiedGuidance = verifiedGuidance(guidance)

        val claims = mutableListOf(
            GroundedNumericClaim(
                claimId = "measurement.SELF_MONITORING_INPUT",
                value = canonical(measurement.value),
                unit = measurement.unit,
                semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
                ownerType = NumericClaimOwnerType.MEASUREMENT,
                ownerId = "SELF_MONITORING_INPUT",
                sourceIds = listOf("USER_MEASUREMENT"),
                factPath = "measurement.value"
            )
        )

        val targetCriterion = evaluation.targetCriterion?.toGrounded().also { criterion ->
            evaluation.targetCriterion?.let {
                claims += criterionClaims(it, isSafety = false)
            }
        }
        val safetyCriteria = evaluation.safetyCriteria.map { criterion ->
            claims += criterionClaims(criterion, isSafety = true)
            criterion.toGrounded()
        }
        val groundedGuidance = verifiedGuidance?.appliedGuidance.orEmpty().map { item ->
            val threshold = item.criterion.glucoseThreshold?.let { range ->
                range.min?.let { value ->
                    claims += guidanceClaim(
                        item = item,
                        suffix = "threshold.min",
                        value = canonical(value),
                        unit = evaluation.unit,
                        semanticType = MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MIN,
                        factPath = "guidance[${item.guidanceId}].criterion.glucoseThreshold.min"
                    )
                }
                range.max?.let { value ->
                    claims += guidanceClaim(
                        item = item,
                        suffix = "threshold.max",
                        value = canonical(value),
                        unit = evaluation.unit,
                        semanticType = MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MAX,
                        factPath = "guidance[${item.guidanceId}].criterion.glucoseThreshold.max"
                    )
                }
                GroundedNumericRange(
                    min = range.min?.let(::canonical),
                    minInclusive = range.minInclusive,
                    max = range.max?.let(::canonical),
                    maxInclusive = range.maxInclusive
                )
            }
            val canonicalFacts = canonicalizeFacts(item, claims)
            GroundedAppliedGuidance(
                guidanceId = item.guidanceId,
                approvedFacts = canonicalFacts,
                sourceIds = item.sourceIds,
                sourceLocation = item.sourceLocation,
                criterion = GroundedGuidanceCriterion(item.criterion.conditions, threshold)
            )
        }
        val sourceIds = (
            evaluation.sourceIds +
                listOfNotNull(evaluation.targetCriterion).flatMap { it.sourceIds } +
                evaluation.safetyCriteria.flatMap { it.sourceIds } +
                groundedGuidance.flatMap { it.sourceIds }
            ).distinct()
        val guidanceCitations = groundedGuidance.flatMap { item ->
            item.sourceIds.mapIndexed { index, sourceId ->
                GroundedSourceCitation(
                    citationId = buildString {
                        append("guidance.${item.guidanceId}.approvedFacts")
                        if (item.sourceIds.size > 1) append(".${index + 1}")
                    },
                    ownerType = CitationOwnerType.GUIDANCE,
                    ownerId = item.guidanceId,
                    sourceId = sourceId,
                    location = item.sourceLocation
                )
            }
        }
        val sourceCitations = ruleCitations + guidanceCitations
        if (sourceCitations.map { it.citationId }.distinct().size != sourceCitations.size) {
            assemblyFailure("sourceCitations.citationId", "Grounded source citation IDs must be unique.")
        }
        if (sourceCitations.map { it.sourceId }.distinct() != sourceIds) {
            assemblyFailure("sourceCitations.sourceId", "Grounded source citations must preserve source first-use order.")
        }
        val context = GroundedClinicalContext(
            contractVersion = "GROUNDING_V2",
            measurement = GroundedMeasurement(
                value = canonical(measurement.value),
                unit = measurement.unit,
                domain = measurement.domain.name,
                measurementContext = measurement.measurementContext,
                population = GroundedPopulation(
                    ageGroup = measurement.population.ageGroup.name,
                    diagnosis = measurement.population.diagnosis.name,
                    pregnancyStatus = measurement.population.pregnancyStatus.name
                )
            ),
            evaluation = GroundedSelfMonitoringEvaluation(
                targetComparison = evaluation.targetComparison,
                safetyAssessment = evaluation.safetyAssessment,
                targetRuleId = evaluation.matchedRuleIds.targetRuleId,
                safetyRuleId = evaluation.matchedRuleIds.safetyRuleId,
                sourceIds = evaluation.sourceIds,
                individualizationCaution = evaluation.individualizationCaution,
                targetCriterion = targetCriterion,
                safetyCriteria = safetyCriteria
            ),
            guidance = groundedGuidance,
            numericClaims = claims,
            sourceIds = sourceIds,
            sourceCitations = sourceCitations
        )
        return GroundedReportRequest(
            context = context,
            responseSchemaId = "GEMINI_GROUNDED_REPORT_V2",
            locale = "ko-KR"
        )
    }

    private fun AppliedClinicalCriterion.toGrounded() = GroundedClinicalCriterion(
        ruleId = ruleId,
        min = min?.let(::canonical),
        minInclusive = minInclusive,
        max = max?.let(::canonical),
        maxInclusive = maxInclusive,
        unit = unit,
        sourceIds = sourceIds
    )

    private fun criterionClaims(
        criterion: AppliedClinicalCriterion,
        isSafety: Boolean
    ): List<GroundedNumericClaim> = buildList {
        criterion.min?.let { value ->
            add(
                ruleClaim(
                    criterion,
                    "min",
                    value,
                    if (isSafety) MedicalNumericSemanticType.SAFETY_RANGE_MIN else MedicalNumericSemanticType.TARGET_RANGE_MIN
                )
            )
        }
        criterion.max?.let { value ->
            add(
                ruleClaim(
                    criterion,
                    "max",
                    value,
                    if (isSafety) MedicalNumericSemanticType.SAFETY_RANGE_MAX else MedicalNumericSemanticType.TARGET_RANGE_MAX
                )
            )
        }
    }

    private fun ruleClaim(
        criterion: AppliedClinicalCriterion,
        boundary: String,
        value: Double,
        semanticType: MedicalNumericSemanticType
    ) = GroundedNumericClaim(
        claimId = "rule.${criterion.ruleId}.$boundary",
        value = canonical(value),
        unit = criterion.unit,
        semanticType = semanticType,
        ownerType = NumericClaimOwnerType.RULE,
        ownerId = criterion.ruleId,
        sourceIds = criterion.sourceIds,
        factPath = "evaluation.criteria[${criterion.ruleId}].$boundary"
    )

    private fun guidanceClaim(
        item: AppliedContextualGuidance,
        suffix: String,
        value: String,
        unit: String,
        semanticType: MedicalNumericSemanticType,
        factPath: String
    ) = GroundedNumericClaim(
        claimId = "guidance.${item.guidanceId}.$suffix",
        value = value,
        unit = unit,
        semanticType = semanticType,
        ownerType = NumericClaimOwnerType.GUIDANCE,
        ownerId = item.guidanceId,
        sourceIds = item.sourceIds,
        factPath = factPath
    )

    private fun canonicalizeFacts(
        item: AppliedContextualGuidance,
        claims: MutableList<GroundedNumericClaim>
    ): JsonObject = canonicalizeElement(item, item.approvedFacts, "approvedFacts", claims) as JsonObject

    private fun canonicalizeElement(
        item: AppliedContextualGuidance,
        element: JsonElement,
        path: String,
        claims: MutableList<GroundedNumericClaim>
    ): JsonElement = when (element) {
        is JsonObject -> buildJsonObject {
            element.forEach { (key, value) ->
                put(key, canonicalizeElement(item, value, "$path.$key", claims))
            }
        }
        is JsonArray -> JsonArray(element.mapIndexed { index, value ->
            canonicalizeElement(item, value, "$path[$index]", claims)
        })
        is JsonNull -> JsonNull
        is JsonPrimitive -> {
            if (element.isString || element.booleanOrNull != null) {
                element
            } else {
                val canonicalValue = canonical(element.content)
                claims += guidanceClaim(
                    item = item,
                    suffix = path,
                    value = canonicalValue,
                    unit = guidanceFactUnit(path),
                    semanticType = MedicalNumericSemanticType.GUIDANCE_FACT,
                    factPath = "guidance[${item.guidanceId}].$path"
                )
                JsonPrimitive(canonicalValue)
            }
        }
    }

    private fun guidanceFactUnit(path: String): String = when {
        path.startsWith("approvedFacts.oralGlucoseGrams.") -> "g"
        path.startsWith("approvedFacts.rapidCarbohydrateGrams.") -> "g"
        path == "approvedFacts.recheckMinutes" -> "min"
        path.endsWith("GlucoseBelow") -> "mg/dL"
        else -> error("Unsupported numeric guidance fact: $path")
    }

    private fun canonical(value: Double): String {
        require(value.isFinite()) { "Medical numeric values must be finite." }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    private fun canonical(value: String): String = runCatching {
        BigDecimal(value).stripTrailingZeros().toPlainString()
    }.getOrElse { throw IllegalArgumentException("Medical numeric values must be decimal numbers.", it) }

    private fun <T> List<T>.collapseAdjacentGroups(): List<T> = filterIndexed { index, value ->
        index == 0 || this[index - 1] != value
    }

    private fun verifiedGuidance(
        selected: GuidanceSelectionResult.Selected?
    ): GuidanceSelectionResult.Selected? {
        if (selected == null) return null
        if (selected.guidanceIds.isEmpty() || selected.guidanceIds.distinct() != selected.guidanceIds) {
            assemblyFailure("guidance.guidanceIds", "Selected guidance IDs must be non-empty and unique.")
        }

        val expectedApplied = selected.guidanceIds.mapIndexed { index, id ->
            val reference = when (val lookup = guidanceRepository.findGuidance(id)) {
                is ReferenceLookupResult.Found -> lookup.value
                is ReferenceLookupResult.NotFound,
                is ReferenceLookupResult.DomainFailure -> assemblyFailure(
                    "guidance.guidanceIds[$index]",
                    "Selected guidance must resolve in the active repository."
                )
            }
            AppliedContextualGuidance(
                guidanceId = reference.guidanceId,
                approvedFacts = reference.approvedFacts,
                sourceIds = reference.sourceIds,
                sourceLocation = reference.sourceLocation,
                criterion = AppliedGuidanceCriterion(reference.conditions, reference.glucoseThreshold)
            )
        }
        if (selected.appliedGuidance != expectedApplied) {
            assemblyFailure("guidance.appliedGuidance", "Selected guidance evidence differs from the active repository.")
        }
        val expectedSources = expectedApplied.flatMap { it.sourceIds }.distinct()
        if (selected.sourceIds != expectedSources) {
            assemblyFailure("guidance.sourceIds", "Selected guidance source order differs from the active repository.")
        }
        return selected
    }

    private fun assemblyFailure(field: String, message: String): Nothing =
        throw GroundedReportRequestAssemblyException(
            GroundingReasonCode.REFERENCE_INTEGRITY_FAILURE,
            field,
            message
        )
}
