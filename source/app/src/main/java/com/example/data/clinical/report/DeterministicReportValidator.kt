package com.example.data.clinical.report

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

class DeterministicReportValidator(
    private val expectedFactory: ExpectedAssertionsFactory = ExpectedAssertionsFactory(),
    private val comparator: ClinicalAssertionComparator = ClinicalAssertionComparator()
) {
    private val languagePolicy = ClinicalLanguagePolicy()

    fun validate(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport
    ): ValidatedClinicalReport {
        val occurrences = MedicalNumberOccurrenceScanner.scan(report)
        val forbiddenLanguage = languagePolicy.inspectForbiddenLanguage(report, occurrences)
        val violations = (
            comparator.compare(expectedFactory.create(context), report.clinicalAssertions) +
                validateNumericClaims(context, report, occurrences, forbiddenLanguage) +
                forbiddenLanguage.matches.map { it.violation } +
                validateDecisionLanguage(
                    context,
                    report,
                    forbiddenLanguage.suppressedUnverifiableLocations
                )
            ).distinctBy { it.code to it.field }
        return if (violations.isEmpty()) {
            ValidatedClinicalReport(true, report, context.sourceIds, emptyList())
        } else {
            ValidatedClinicalReport(false, null, context.sourceIds, violations)
        }
    }

    private fun validateDecisionLanguage(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport,
        suppressedUnverifiableLocations: Set<DecisionLanguageLocation> = emptySet()
    ): List<GroundingViolation> = languagePolicy.validate(context, report, suppressedUnverifiableLocations)

    private fun validateNumericClaims(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport,
        occurrences: List<MedicalNumberOccurrence>,
        forbiddenLanguage: ForbiddenLanguageAssessment
    ): List<GroundingViolation> {
        val claims = report.numericClaims
        val claimsByLocation = claims.groupBy { it.location() }

        return buildList {
            occurrences.forEach { occurrence ->
                val matchingClaims = claimsByLocation[occurrence.location()].orEmpty()
                when {
                    occurrence.bareClinicalCandidate &&
                        forbiddenLanguage.numberLocations[occurrence] in
                        forbiddenLanguage.suppressedUnverifiableLocations -> Unit

                    occurrence.bareClinicalCandidate -> add(
                        violation(
                            GroundingViolationCode.UNVERIFIABLE_CLAIM,
                            occurrence.fieldPath,
                            JsonPrimitive(occurrence.rawText),
                            null,
                            "Clinical body number has no verifiable unit."
                        )
                    )

                    matchingClaims.isEmpty() -> add(
                        violation(
                            GroundingViolationCode.UNREGISTERED_BODY_NUMBER,
                            occurrence.fieldPath,
                            JsonPrimitive(occurrence.rawText),
                            null,
                            "Report body number is not registered by a numeric claim."
                        )
                    )

                    matchingClaims.size > 1 -> add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            occurrence.fieldPath,
                            JsonPrimitive(matchingClaims.size),
                            JsonPrimitive(1),
                            "Report body number must have exactly one numeric claim."
                        )
                    )

                    matchingClaims.single().value != occurrence.value ||
                        matchingClaims.single().unit != occurrence.unit -> add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            occurrence.fieldPath,
                            JsonPrimitive("${matchingClaims.single().value} ${matchingClaims.single().unit}"),
                            JsonPrimitive("${occurrence.value} ${occurrence.unit}"),
                            "Reported numeric claim does not match the body occurrence."
                        )
                    )
                }
            }

            val scannedLocations = occurrences.map { it.location() }.toSet()
            val occurrenceIdCounts = claims.groupingBy { it.occurrenceId }.eachCount()
            claims.forEachIndexed { index, claim ->
                if (occurrenceIdCounts.getValue(claim.occurrenceId) > 1) {
                    add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            "numericClaims[$index].occurrenceId",
                            JsonPrimitive(claim.occurrenceId),
                            null,
                            "Reported numeric claim occurrence IDs must be unique."
                        )
                    )
                }
                if (claimsByLocation.getValue(claim.location()).size > 1) {
                    add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            "numericClaims[$index].bodyField",
                            JsonPrimitive(claim.bodyField.name),
                            null,
                            "Reported numeric claim locations must be unique."
                        )
                    )
                }
                if (claim.location() !in scannedLocations) {
                    add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            "numericClaims[$index].bodyField",
                            JsonPrimitive(claim.bodyField.name),
                            null,
                            "Reported numeric claim location has no body occurrence."
                        )
                    )
                }
            }

            val approvedById = context.numericClaims.associateBy { it.claimId }
            claims.forEachIndexed { index, claim ->
                val approved = approvedById[claim.approvedClaimId]
                if (approved == null) {
                    add(
                        violation(
                            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                            "numericClaims[$index].approvedClaimId",
                            JsonPrimitive(claim.approvedClaimId),
                            null,
                            "Reported numeric claim is not in the approved inventory."
                        )
                    )
                } else {
                    compareClaimField(index, "value", JsonPrimitive(claim.value), JsonPrimitive(approved.value))?.let(::add)
                    compareClaimField(index, "unit", JsonPrimitive(claim.unit), JsonPrimitive(approved.unit))?.let(::add)
                    compareClaimField(index, "semanticType", JsonPrimitive(claim.semanticType.name), JsonPrimitive(approved.semanticType.name))?.let(::add)
                    compareClaimField(index, "ownerType", JsonPrimitive(claim.ownerType.name), JsonPrimitive(approved.ownerType.name))?.let(::add)
                    compareClaimField(index, "ownerId", JsonPrimitive(claim.ownerId), JsonPrimitive(approved.ownerId))?.let(::add)
                    compareClaimField(index, "sourceIds", claim.sourceIds.toJsonArray(), approved.sourceIds.toJsonArray())?.let(::add)
                }
            }
        }
    }

    private fun compareClaimField(
        index: Int,
        name: String,
        actual: JsonElement,
        approved: JsonElement
    ): GroundingViolation? = if (actual == approved) {
        null
    } else {
        violation(
            GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
            "numericClaims[$index].$name",
            actual,
            approved,
            "Reported numeric claim differs from the approved inventory."
        )
    }

    private fun violation(
        code: GroundingViolationCode,
        field: String,
        aiValue: JsonElement?,
        approvedValue: JsonElement?,
        message: String
    ) = GroundingViolation(
        code,
        field,
        GroundingViolationValue.fromNullable(aiValue),
        GroundingViolationValue.fromNullable(approvedValue),
        message
    )

    private fun ReportedNumericClaim.location() = NumericLocation(bodyField, actionItemIndex, occurrenceIndex)

    private fun MedicalNumberOccurrence.location() = NumericLocation(field, actionItemIndex, occurrenceIndex)

    private fun List<String>.toJsonArray() = JsonArray(map(::JsonPrimitive))

    private data class NumericLocation(
        val bodyField: ReportBodyField,
        val actionItemIndex: Int?,
        val occurrenceIndex: Int
    )
}
