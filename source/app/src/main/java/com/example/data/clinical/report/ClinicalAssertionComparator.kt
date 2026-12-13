package com.example.data.clinical.report

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

class ClinicalAssertionComparator {
    private val json = Json { encodeDefaults = true }

    fun compare(
        expected: GeminiClinicalAssertions,
        actual: GeminiClinicalAssertions
    ): List<GroundingViolation> {
        val violations = mutableListOf<GroundingViolation>()
        compareElements(
            field = "clinicalAssertions",
            expected = json.encodeToJsonElement(GeminiClinicalAssertions.serializer(), expected),
            actual = json.encodeToJsonElement(GeminiClinicalAssertions.serializer(), actual),
            violations = violations
        )
        return violations.distinctBy { it.code to it.field }
    }

    private fun compareElements(
        field: String,
        expected: JsonElement?,
        actual: JsonElement?,
        violations: MutableList<GroundingViolation>
    ) {
        if (expected == actual) return
        when {
            expected is JsonObject && actual is JsonObject -> {
                expected.forEach { (key, expectedValue) ->
                    compareElements("$field.$key", expectedValue, actual[key], violations)
                }
                actual.forEach { (key, actualValue) ->
                    if (key !in expected) {
                        compareEveryActualLeaf("$field.$key", actualValue, violations)
                    }
                }
            }
            expected is JsonArray && actual is JsonArray -> {
                val commonSize = minOf(expected.size, actual.size)
                repeat(commonSize) { index ->
                    compareElements("$field[$index]", expected[index], actual[index], violations)
                }
                if (expected.size != actual.size) {
                    val index = commonSize
                    compareElements(
                        "$field[$index]",
                        expected.getOrNull(index),
                        actual.getOrNull(index),
                        violations
                    )
                }
            }
            expected is JsonObject || expected is JsonArray ->
                compareFirstExpectedLeaf(field, expected, actual, violations)
            actual is JsonObject || actual is JsonArray ->
                compareFirstActualLeaf(field, expected, actual, violations)
            else -> addViolation(field, expected, actual, violations)
        }
    }

    private fun compareFirstExpectedLeaf(
        field: String,
        expected: JsonElement,
        actual: JsonElement?,
        violations: MutableList<GroundingViolation>
    ) {
        when (expected) {
            is JsonObject -> expected.entries.firstOrNull()?.let { (key, value) ->
                compareElements("$field.$key", value, actual, violations)
            } ?: addViolation(field, expected, actual, violations)
            is JsonArray -> expected.firstOrNull()?.let { value ->
                compareElements("$field[0]", value, actual, violations)
            } ?: addViolation(field, expected, actual, violations)
            else -> addViolation(field, expected, actual, violations)
        }
    }

    private fun compareFirstActualLeaf(
        field: String,
        expected: JsonElement?,
        actual: JsonElement,
        violations: MutableList<GroundingViolation>
    ) {
        when (actual) {
            is JsonObject -> actual.entries.firstOrNull()?.let { (key, value) ->
                compareElements("$field.$key", expected, value, violations)
            } ?: addViolation(field, expected, actual, violations)
            is JsonArray -> actual.firstOrNull()?.let { value ->
                compareElements("$field[0]", expected, value, violations)
            } ?: addViolation(field, expected, actual, violations)
            else -> addViolation(field, expected, actual, violations)
        }
    }

    private fun compareEveryActualLeaf(
        field: String,
        actual: JsonElement,
        violations: MutableList<GroundingViolation>
    ) {
        when (actual) {
            is JsonObject -> if (actual.isEmpty()) {
                addViolation(field, null, actual, violations)
            } else {
                actual.forEach { (key, value) ->
                    compareEveryActualLeaf("$field.$key", value, violations)
                }
            }
            is JsonArray -> if (actual.isEmpty()) {
                addViolation(field, null, actual, violations)
            } else {
                actual.forEachIndexed { index, value ->
                    compareEveryActualLeaf("$field[$index]", value, violations)
                }
            }
            else -> addViolation(field, null, actual, violations)
        }
    }

    private fun addViolation(
        field: String,
        approvedValue: JsonElement?,
        aiValue: JsonElement?,
        violations: MutableList<GroundingViolation>
    ) {
        violations += GroundingViolation(
            code = codeFor(field),
            field = field,
            aiValue = GroundingViolationValue.fromNullable(aiValue),
            approvedValue = GroundingViolationValue.fromNullable(approvedValue),
            message = "Gemini assertion differs from the approved context."
        )
    }

    private fun codeFor(path: String) = when {
        path.startsWith("clinicalAssertions.sourceCitations") ||
            path.contains(".sourceIds") ||
            path.contains(".sourceLocation") -> GroundingViolationCode.SOURCE_MISMATCH
        path == "clinicalAssertions.measurement.value" ||
            path == "clinicalAssertions.measurement.unit" -> GroundingViolationCode.MEASUREMENT_MISMATCH
        path.startsWith("clinicalAssertions.measurement") ||
            path == "clinicalAssertions.contractVersion" -> GroundingViolationCode.CONTEXT_MISMATCH
        path.endsWith("individualizationCaution") -> GroundingViolationCode.CAUTION_MISMATCH
        path.startsWith("clinicalAssertions.evaluation") -> GroundingViolationCode.CLASSIFICATION_MISMATCH
        path.startsWith("clinicalAssertions.guidance") -> GroundingViolationCode.GUIDANCE_MISMATCH
        else -> GroundingViolationCode.UNVERIFIABLE_CLAIM
    }
}
