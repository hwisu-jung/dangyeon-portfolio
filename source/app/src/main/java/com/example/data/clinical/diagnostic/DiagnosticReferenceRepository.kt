package com.example.data.clinical.diagnostic

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class DiagnosticReferenceRepository private constructor(
    val dataset: DiagnosticReferenceDataset,
    private val testsByKey: Map<String, DiagnosticTest>,
    private val rulesById: Map<String, DiagnosticRule>,
    private val sourcesById: Map<String, DiagnosticSource>
) {
    fun findTest(testKey: String): DiagnosticLookupResult<DiagnosticTest> =
        testsByKey[testKey]?.let { DiagnosticLookupResult.Found(it) }
            ?: DiagnosticLookupResult.NotFound(DiagnosticLookupErrorCode.UNSUPPORTED_TEST, testKey)

    fun findRule(ruleId: String): DiagnosticLookupResult<DiagnosticRule> =
        rulesById[ruleId]?.let { DiagnosticLookupResult.Found(it) }
            ?: DiagnosticLookupResult.NotFound(DiagnosticLookupErrorCode.RULE_NOT_FOUND, ruleId)

    fun findSource(sourceId: String): DiagnosticLookupResult<DiagnosticSource> =
        sourcesById[sourceId]?.let { DiagnosticLookupResult.Found(it) }
            ?: DiagnosticLookupResult.NotFound(DiagnosticLookupErrorCode.SOURCE_NOT_FOUND, sourceId)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun fromJson(jsonText: String): DiagnosticReferenceRepository = try {
            val dataset = json.decodeFromString<DiagnosticReferenceDataset>(jsonText)
            val violations = validateIdentityAndSources(dataset) + validateRanges(dataset)
            if (violations.isNotEmpty()) throw DiagnosticDatasetIntegrityException(violations)
            DiagnosticReferenceRepository(
                dataset = dataset,
                testsByKey = dataset.tests.associateBy { it.testKey },
                rulesById = dataset.tests.flatMap { it.rules }.associateBy { it.ruleId },
                sourcesById = dataset.sources.associateBy { it.sourceId }
            )
        } catch (error: SerializationException) {
            throw DiagnosticDatasetIntegrityException(
                violations = listOf(
                    DiagnosticDatasetViolation(
                        code = DiagnosticDatasetViolationCode.MALFORMED_DATASET,
                        path = "$",
                        message = "진단 기준 JSON을 파싱할 수 없습니다."
                    )
                ),
                cause = error
            )
        }

        private fun validateIdentityAndSources(dataset: DiagnosticReferenceDataset): List<DiagnosticDatasetViolation> {
            val violations = mutableListOf<DiagnosticDatasetViolation>()
            val allRules = dataset.tests.flatMap { it.rules }
            val requiredIds = buildList {
                dataset.tests.forEachIndexed { index, test ->
                    add("$.tests[$index].testKey" to test.testKey)
                    test.rules.forEachIndexed { ruleIndex, rule -> add("$.tests[$index].rules[$ruleIndex].ruleId" to rule.ruleId) }
                }
                dataset.sources.forEachIndexed { index, source -> add("$.sources[$index].sourceId" to source.sourceId) }
            }
            requiredIds.filter { (_, value) -> value.isBlank() }.forEach { (path, _) ->
                violations += DiagnosticDatasetViolation(DiagnosticDatasetViolationCode.MALFORMED_DATASET, path, "필수 ID는 비어 있을 수 없습니다.")
            }
            fun duplicates(values: List<String>) = values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            duplicates(dataset.tests.map { it.testKey }).forEach { id ->
                violations += DiagnosticDatasetViolation(DiagnosticDatasetViolationCode.DUPLICATE_TEST_KEY, "$.tests[testKey=$id]", "testKey가 중복되었습니다: $id")
            }
            duplicates(allRules.map { it.ruleId }).forEach { id ->
                violations += DiagnosticDatasetViolation(DiagnosticDatasetViolationCode.DUPLICATE_RULE_ID, "$.tests.rules[ruleId=$id]", "ruleId가 중복되었습니다: $id")
            }
            duplicates(dataset.sources.map { it.sourceId }).forEach { id ->
                violations += DiagnosticDatasetViolation(DiagnosticDatasetViolationCode.DUPLICATE_SOURCE_ID, "$.sources[sourceId=$id]", "sourceId가 중복되었습니다: $id")
            }
            val knownSources = dataset.sources.map { it.sourceId }.toSet()
            allRules.forEach { rule ->
                if (rule.sourceIds.isEmpty() || rule.sourceIds.any { it !in knownSources }) {
                    violations += DiagnosticDatasetViolation(DiagnosticDatasetViolationCode.MISSING_SOURCE_REFERENCE, "$.tests.rules[ruleId=${rule.ruleId}].sourceIds", "규칙의 출처 연결이 비어 있거나 존재하지 않습니다.")
                }
            }
            return violations
        }

        private fun validateRanges(dataset: DiagnosticReferenceDataset): List<DiagnosticDatasetViolation> =
            dataset.tests.flatMap { test ->
                val violations = mutableListOf<DiagnosticDatasetViolation>()
                val path = "$.tests[testKey=${test.testKey}].rules"
                val sorted = test.rules.sortedBy { it.range.min ?: Double.NEGATIVE_INFINITY }

                sorted.forEach { rule ->
                    val min = rule.range.min
                    val max = rule.range.max
                    if (min != null && max != null &&
                        (min > max || (min == max && !(rule.range.minInclusive && rule.range.maxInclusive)))
                    ) {
                        violations += DiagnosticDatasetViolation(
                            DiagnosticDatasetViolationCode.EMPTY_RANGE,
                            "$path[ruleId=${rule.ruleId}].range",
                            "유효값이 없는 판정 구간입니다."
                        )
                    }
                }

                if (sorted.isEmpty() || sorted.first().range.min != null || sorted.last().range.max != null) {
                    violations += DiagnosticDatasetViolation(
                        DiagnosticDatasetViolationCode.UNBOUNDED_RANGE_MISSING,
                        path,
                        "첫 구간의 하한과 마지막 구간의 상한은 열려 있어야 합니다."
                    )
                }

                sorted.zipWithNext().forEach { (left, right) ->
                    val leftMax = left.range.max
                    val rightMin = right.range.min
                    when {
                        leftMax == null || rightMin == null || leftMax > rightMin ->
                            violations += DiagnosticDatasetViolation(
                                DiagnosticDatasetViolationCode.OVERLAPPING_RANGES,
                                path,
                                "인접 판정 구간이 겹칩니다: ${left.ruleId}, ${right.ruleId}"
                            )
                        leftMax < rightMin ->
                            violations += DiagnosticDatasetViolation(
                                DiagnosticDatasetViolationCode.GAP_BETWEEN_RANGES,
                                path,
                                "인접 판정 구간 사이에 공백이 있습니다: ${left.ruleId}, ${right.ruleId}"
                            )
                        left.range.maxInclusive && right.range.minInclusive ->
                            violations += DiagnosticDatasetViolation(
                                DiagnosticDatasetViolationCode.OVERLAPPING_RANGES,
                                path,
                                "경계값을 양쪽 구간이 모두 포함합니다: $leftMax"
                            )
                        !left.range.maxInclusive && !right.range.minInclusive ->
                            violations += DiagnosticDatasetViolation(
                                DiagnosticDatasetViolationCode.GAP_BETWEEN_RANGES,
                                path,
                                "경계값을 어느 구간도 포함하지 않습니다: $leftMax"
                            )
                    }
                }
                violations
            }
    }
}
