package com.example.data.clinical.diagnostic

class ClinicalRuleEngine(
    private val repository: DiagnosticReferenceRepository
) {
    fun evaluate(input: ClinicalMeasurementInput): ClinicalEvaluation {
        val test = when (val lookup = repository.findTest(input.testKey)) {
            is DiagnosticLookupResult.Found -> lookup.value
            is DiagnosticLookupResult.NotFound -> return rejected(
                ClinicalEvaluationErrorCode.UNSUPPORTED_TEST,
                "testKey",
                "지원하지 않는 검사 항목입니다: ${input.testKey}"
            )
        }

        if (!input.value.isFinite() || input.value < 0.0) {
            return rejected(
                ClinicalEvaluationErrorCode.INVALID_INPUT,
                "value",
                "검사 수치는 0 이상의 유한한 숫자여야 합니다."
            )
        }

        if (input.unit != test.unit) {
            return rejected(
                ClinicalEvaluationErrorCode.UNIT_MISMATCH,
                "unit",
                "검사 단위는 ${test.unit}이어야 합니다."
            )
        }

        validateMeasurementContext(test.measurementContext, input.measurementContext)?.let { return it }

        val matchedRule = test.rules.singleOrNull { rule ->
            val range = rule.range
            val lowerMatches = range.min == null || input.value > range.min ||
                (range.minInclusive && input.value == range.min)
            val upperMatches = range.max == null || input.value < range.max ||
                (range.maxInclusive && input.value == range.max)
            lowerMatches && upperMatches
        } ?: return rejected(
            ClinicalEvaluationErrorCode.NO_MATCHING_RULE,
            "value",
            "입력값에 일치하는 진단 기준을 찾지 못했습니다."
        )

        return ClinicalEvaluation.Evaluated(
            input = input,
            resultCode = matchedRule.resultCode,
            clinicalLabel = matchedRule.clinicalLabel,
            displayLabel = matchedRule.displayLabel,
            matchedRuleId = matchedRule.ruleId,
            sourceIds = matchedRule.sourceIds.toList(),
            safetyNoticeCode = ClinicalSafetyNoticeCode.SINGLE_RESULT_NOT_DIAGNOSIS,
            safetyMessage = SAFETY_MESSAGE,
            medicalReviewRequired = repository.dataset.confirmationPolicy.medicalReviewRequired
        )
    }

    private fun rejected(
        code: ClinicalEvaluationErrorCode,
        field: String,
        message: String
    ) = ClinicalEvaluation.Rejected(code, field, message)

    private data class ContextCheck(
        val field: String,
        val observed: Any?,
        val matches: Boolean
    )

    private fun validateMeasurementContext(
        required: DiagnosticMeasurementContext,
        observed: ClinicalMeasurementContext
    ): ClinicalEvaluation.Rejected? {
        val checks = buildList {
            val fastingMinimum = required.pretestFastingHoursMin ?: required.fastingHoursMin
            val fastingMaximum = required.pretestFastingHoursMax
            if (fastingMinimum != null || fastingMaximum != null) {
                add(
                    ContextCheck(
                        field = "measurementContext.fastingHours",
                        observed = observed.fastingHours,
                        matches = observed.fastingHours != null &&
                            (fastingMinimum == null || observed.fastingHours >= fastingMinimum) &&
                            (fastingMaximum == null || observed.fastingHours <= fastingMaximum)
                    )
                )
            }
            required.glucoseLoadGrams?.let { expected ->
                add(
                    ContextCheck(
                        "measurementContext.glucoseLoadGrams",
                        observed.glucoseLoadGrams,
                        observed.glucoseLoadGrams == expected
                    )
                )
            }
            required.minutesAfterLoad?.let { expected ->
                add(
                    ContextCheck(
                        "measurementContext.minutesAfterLoad",
                        observed.minutesAfterLoad,
                        observed.minutesAfterLoad == expected
                    )
                )
            }
            required.ordinaryMealResultAllowed?.let { allowed ->
                add(
                    ContextCheck(
                        "measurementContext.ordinaryMealResult",
                        observed.ordinaryMealResult,
                        allowed || observed.ordinaryMealResult == false
                    )
                )
            }
            if (required.standardizedAssayRequired == true) {
                add(
                    ContextCheck(
                        "measurementContext.standardizedAssay",
                        observed.standardizedAssay,
                        observed.standardizedAssay == true
                    )
                )
            }
        }

        checks.firstOrNull { it.observed == null }?.let { missing ->
            return rejected(
                ClinicalEvaluationErrorCode.INPUT_CONFIRMATION_REQUIRED,
                missing.field,
                "판정을 위해 측정 조건 확인이 필요합니다."
            )
        }
        checks.firstOrNull { !it.matches }?.let { mismatch ->
            return rejected(
                ClinicalEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT,
                mismatch.field,
                "입력한 측정 조건에는 이 진단 기준을 적용할 수 없습니다."
            )
        }
        return null
    }

    private companion object {
        const val SAFETY_MESSAGE =
            "이 결과는 진료지침 기반의 참고 설명이며, 단일 검사 결과만으로 확진할 수 없습니다. 의료기관의 확인이 필요합니다."
    }
}
