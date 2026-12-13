package com.example.data.clinical.diagnostic

enum class DiagnosticDatasetViolationCode {
    MALFORMED_DATASET, DUPLICATE_TEST_KEY, DUPLICATE_RULE_ID, DUPLICATE_SOURCE_ID,
    MISSING_SOURCE_REFERENCE, EMPTY_RANGE, OVERLAPPING_RANGES, GAP_BETWEEN_RANGES,
    UNBOUNDED_RANGE_MISSING
}

data class DiagnosticDatasetViolation(val code: DiagnosticDatasetViolationCode, val path: String, val message: String)

class DiagnosticDatasetIntegrityException(
    val violations: List<DiagnosticDatasetViolation>, cause: Throwable? = null
) : IllegalArgumentException(
    violations.joinToString(separator = "; ") { "${it.code}@${it.path}: ${it.message}" }, cause
)

enum class DiagnosticLookupErrorCode {
    UNSUPPORTED_TEST,
    RULE_NOT_FOUND,
    SOURCE_NOT_FOUND
}

sealed interface DiagnosticLookupResult<out T> {
    data class Found<T>(val value: T) : DiagnosticLookupResult<T>
    data class NotFound(
        val code: DiagnosticLookupErrorCode,
        val requestedId: String
    ) : DiagnosticLookupResult<Nothing>
}
