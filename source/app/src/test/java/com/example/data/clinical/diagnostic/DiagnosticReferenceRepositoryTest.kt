package com.example.data.clinical.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DiagnosticReferenceRepositoryTest {
    @Test
    fun rejectsDuplicateTestKey() {
        val duplicate = diagnosticTestJson() + "," + diagnosticTestJson()
        assertViolation(DiagnosticDatasetViolationCode.DUPLICATE_TEST_KEY) {
            DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson(testsJson = duplicate))
        }
    }

    @Test
    fun rejectsDuplicateRuleIdAcrossTests() {
        val second = diagnosticTestJson(testKey = "second_test")
        assertViolation(DiagnosticDatasetViolationCode.DUPLICATE_RULE_ID) {
            DiagnosticReferenceRepository.fromJson(
                validDiagnosticDatasetJson(testsJson = diagnosticTestJson() + "," + second)
            )
        }
    }

    @Test
    fun rejectsDuplicateSourceId() {
        assertViolation(DiagnosticDatasetViolationCode.DUPLICATE_SOURCE_ID) {
            DiagnosticReferenceRepository.fromJson(
                validDiagnosticDatasetJson(sourcesJson = VALID_SOURCE_JSON + "," + VALID_SOURCE_JSON)
            )
        }
    }

    @Test
    fun rejectsRuleWithoutSourceReference() {
        val rules = VALID_RULES_JSON.replace("[\"SOURCE-1\"]", "[]")
        assertViolation(DiagnosticDatasetViolationCode.MISSING_SOURCE_REFERENCE) {
            DiagnosticReferenceRepository.fromJson(
                validDiagnosticDatasetJson(testsJson = diagnosticTestJson(rulesJson = rules))
            )
        }
    }

    @Test
    fun rejectsRuleReferencingUnknownSource() {
        val rules = VALID_RULES_JSON.replace("SOURCE-1", "UNKNOWN-SOURCE")
        assertViolation(DiagnosticDatasetViolationCode.MISSING_SOURCE_REFERENCE) {
            DiagnosticReferenceRepository.fromJson(
                validDiagnosticDatasetJson(testsJson = diagnosticTestJson(rulesJson = rules))
            )
        }
    }

    @Test
    fun rejectsBlankTestKey() {
        assertViolation(DiagnosticDatasetViolationCode.MALFORMED_DATASET) {
            DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson(testsJson = diagnosticTestJson(testKey = " ")))
        }
    }

    @Test
    fun rejectsBlankRuleId() {
        val rules = VALID_RULES_JSON.replace("\"FPG-NORMAL\"", "\" \"")
        assertViolation(DiagnosticDatasetViolationCode.MALFORMED_DATASET) {
            DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson(testsJson = diagnosticTestJson(rulesJson = rules)))
        }
    }

    @Test
    fun rejectsBlankSourceId() {
        val source = VALID_SOURCE_JSON.replace("\"SOURCE-1\"", "\" \"")
        assertViolation(DiagnosticDatasetViolationCode.MALFORMED_DATASET) {
            DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson(sourcesJson = source))
        }
    }

    @Test
    fun rejectsRangeWhoseMinimumExceedsMaximum() {
        val rules = VALID_RULES_JSON.replace(
            "\"min\": 100.0, \"minInclusive\": true, \"max\": 126.0",
            "\"min\": 130.0, \"minInclusive\": true, \"max\": 126.0"
        )
        assertRangeViolation(DiagnosticDatasetViolationCode.EMPTY_RANGE, rules)
    }

    @Test
    fun rejectsSingleBoundaryExcludedByItsOwnRange() {
        val rules = VALID_RULES_JSON.replace(
            "\"min\": 100.0, \"minInclusive\": true, \"max\": 126.0, \"maxInclusive\": false",
            "\"min\": 100.0, \"minInclusive\": false, \"max\": 100.0, \"maxInclusive\": false"
        )
        assertRangeViolation(DiagnosticDatasetViolationCode.EMPTY_RANGE, rules)
    }

    @Test
    fun rejectsNumericallyOverlappingRanges() {
        val rules = VALID_RULES_JSON.replace("\"max\": 100.0", "\"max\": 110.0")
        assertRangeViolation(DiagnosticDatasetViolationCode.OVERLAPPING_RANGES, rules)
    }

    @Test
    fun rejectsBoundaryIncludedByBothAdjacentRanges() {
        val rules = VALID_RULES_JSON.replace(
            "\"max\": 100.0, \"maxInclusive\": false",
            "\"max\": 100.0, \"maxInclusive\": true"
        )
        assertRangeViolation(DiagnosticDatasetViolationCode.OVERLAPPING_RANGES, rules)
    }

    @Test
    fun rejectsNumericGapBetweenRanges() {
        val rules = VALID_RULES_JSON.replace("\"max\": 100.0", "\"max\": 90.0")
        assertRangeViolation(DiagnosticDatasetViolationCode.GAP_BETWEEN_RANGES, rules)
    }

    @Test
    fun rejectsBoundaryExcludedByBothAdjacentRanges() {
        val rules = VALID_RULES_JSON.replace(
            "\"min\": 100.0, \"minInclusive\": true",
            "\"min\": 100.0, \"minInclusive\": false"
        )
        assertRangeViolation(DiagnosticDatasetViolationCode.GAP_BETWEEN_RANGES, rules)
    }

    @Test
    fun rejectsMissingLowerUnboundedRange() {
        val rules = VALID_RULES_JSON.replace("\"min\": null", "\"min\": 0.0")
        assertRangeViolation(DiagnosticDatasetViolationCode.UNBOUNDED_RANGE_MISSING, rules)
    }

    @Test
    fun rejectsMissingUpperUnboundedRange() {
        val rules = VALID_RULES_JSON.replace("\"max\": null", "\"max\": 300.0")
        assertRangeViolation(DiagnosticDatasetViolationCode.UNBOUNDED_RANGE_MISSING, rules)
    }

    @Test
    fun parsesCompleteDiagnosticDataset() {
        val repository = DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson())

        assertEquals("test-diagnostic-ranges", repository.dataset.datasetId)
        assertEquals(1, repository.dataset.tests.size)
        assertEquals(3, repository.dataset.tests.single().rules.size)
    }

    @Test
    fun wrapsMalformedJsonAsDatasetIntegrityFailure() {
        val error = assertThrows(DiagnosticDatasetIntegrityException::class.java) {
            DiagnosticReferenceRepository.fromJson("{not-json")
        }

        assertEquals(1, error.violations.size)
        assertEquals(DiagnosticDatasetViolationCode.MALFORMED_DATASET, error.violations.single().code)
        assertEquals("$", error.violations.single().path)
        assertNotNull(error.cause)
    }

    @Test
    fun rejectsRangeWithOmittedMinimumAsMalformedDataset() {
        val json = validDiagnosticDatasetJson().replace(
            "\"min\": null, \"minInclusive\"",
            "\"minInclusive\""
        )

        val error = assertThrows(DiagnosticDatasetIntegrityException::class.java) {
            DiagnosticReferenceRepository.fromJson(json)
        }

        assertEquals(1, error.violations.size)
        assertEquals(DiagnosticDatasetViolationCode.MALFORMED_DATASET, error.violations.single().code)
        assertEquals("$", error.violations.single().path)
        assertNotNull(error.cause)
    }

    @Test
    fun rejectsRangeWithOmittedMaximumAsMalformedDataset() {
        val json = validDiagnosticDatasetJson().replace(
            ", \"max\": null, \"maxInclusive\"",
            ", \"maxInclusive\""
        )

        val error = assertThrows(DiagnosticDatasetIntegrityException::class.java) {
            DiagnosticReferenceRepository.fromJson(json)
        }

        assertEquals(1, error.violations.size)
        assertEquals(DiagnosticDatasetViolationCode.MALFORMED_DATASET, error.violations.single().code)
        assertEquals("$", error.violations.single().path)
        assertNotNull(error.cause)
    }

    @Test
    fun accumulatesDistinctViolationsFromOneCorruptDataset() {
        val rules = VALID_RULES_JSON.replace("SOURCE-1", "UNKNOWN-SOURCE")
        val json = validDiagnosticDatasetJson(testsJson = diagnosticTestJson(testKey = " ", rulesJson = rules))

        val error = assertThrows(DiagnosticDatasetIntegrityException::class.java) {
            DiagnosticReferenceRepository.fromJson(json)
        }

        val violationCodes = error.violations.map { it.code }.toSet()
        assertEquals(
            setOf(
                DiagnosticDatasetViolationCode.MALFORMED_DATASET,
                DiagnosticDatasetViolationCode.MISSING_SOURCE_REFERENCE
            ),
            violationCodes
        )
    }

    @Test
    fun findsTestRuleAndSourceByExactId() {
        val repository = DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson())
        assertEquals("공복혈장포도당", (repository.findTest("fasting_plasma_glucose") as DiagnosticLookupResult.Found<DiagnosticTest>).value.displayName)
        assertEquals("DIABETES_DIAGNOSTIC_CRITERION", (repository.findRule("FPG-DIABETES") as DiagnosticLookupResult.Found<DiagnosticRule>).value.resultCode)
        assertEquals("2025 당뇨병 진료지침", (repository.findSource("SOURCE-1") as DiagnosticLookupResult.Found<DiagnosticSource>).value.documentTitle)
    }

    @Test
    fun returnsUnsupportedTestWithoutAliasOrCaseGuessing() {
        val repository = DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson())
        val aliasResult = repository.findTest("FPG") as DiagnosticLookupResult.NotFound
        val caseResult = repository.findTest("FASTING_PLASMA_GLUCOSE") as DiagnosticLookupResult.NotFound
        assertEquals(DiagnosticLookupErrorCode.UNSUPPORTED_TEST, aliasResult.code)
        assertEquals("FPG", aliasResult.requestedId)
        assertEquals(DiagnosticLookupErrorCode.UNSUPPORTED_TEST, caseResult.code)
    }

    @Test
    fun returnsExplicitNotFoundCodesForUnknownRuleAndSource() {
        val repository = DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson())
        val rule = repository.findRule("UNKNOWN-RULE") as DiagnosticLookupResult.NotFound
        val source = repository.findSource("UNKNOWN-SOURCE") as DiagnosticLookupResult.NotFound
        assertEquals(DiagnosticLookupErrorCode.RULE_NOT_FOUND, rule.code)
        assertEquals(DiagnosticLookupErrorCode.SOURCE_NOT_FOUND, source.code)
    }

    private fun assertViolation(
        expected: DiagnosticDatasetViolationCode,
        block: () -> Unit
    ) {
        val error = assertThrows(
            DiagnosticDatasetIntegrityException::class.java,
            org.junit.function.ThrowingRunnable { block() }
        )
        org.junit.Assert.assertTrue(error.violations.any { it.code == expected })
    }

    private fun assertRangeViolation(code: DiagnosticDatasetViolationCode, rulesJson: String) {
        assertViolation(code) {
            DiagnosticReferenceRepository.fromJson(
                validDiagnosticDatasetJson(testsJson = diagnosticTestJson(rulesJson = rulesJson))
            )
        }
    }
}
