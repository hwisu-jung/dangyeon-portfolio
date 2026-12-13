package com.example.data.clinical.diagnostic

import org.junit.Assert.assertEquals
import org.junit.Test

class ClinicalRuleEngineTest {
    private val repository = DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson())
    private val engine = ClinicalRuleEngine(repository)

    @Test
    fun rejectsUnsupportedTestBeforeOtherInputErrors() {
        val result = engine.evaluate(
            input(testKey = "FPG", value = Double.NaN, unit = "mmol/L")
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.UNSUPPORTED_TEST, result.code)
        assertEquals("testKey", result.field)
    }

    @Test
    fun rejectsNonFiniteAndNegativeValues() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.1).forEach { value ->
            val result = engine.evaluate(input(value = value)).requireRejected()
            assertEquals(ClinicalEvaluationErrorCode.INVALID_INPUT, result.code)
            assertEquals("value", result.field)
        }
    }

    @Test
    fun rejectsInvalidValueBeforeUnitMismatch() {
        val result = engine.evaluate(
            input(value = Double.NaN, unit = "mmol/L")
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.INVALID_INPUT, result.code)
    }

    @Test
    fun rejectsUnitWithoutTrimmingCaseCorrectionOrConversion() {
        listOf("mg/dl", " mg/dL", "mg/dL ", "mmol/L", "").forEach { unit ->
            val result = engine.evaluate(input(unit = unit)).requireRejected()
            assertEquals(ClinicalEvaluationErrorCode.UNIT_MISMATCH, result.code)
            assertEquals("unit", result.field)
        }
    }

    @Test
    fun requestsConfirmationWhenRequiredFastingHoursAreMissing() {
        val result = engine.evaluate(
            input(measurementContext = ClinicalMeasurementContext())
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.INPUT_CONFIRMATION_REQUIRED, result.code)
        assertEquals("measurementContext.fastingHours", result.field)
    }

    @Test
    fun rejectsInsufficientFastingHours() {
        val result = engine.evaluate(
            input(measurementContext = ClinicalMeasurementContext(fastingHours = 7))
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT, result.code)
        assertEquals("measurementContext.fastingHours", result.field)
    }

    @Test
    fun requestsMissingOgttFieldBeforeReportingAnEarlierMismatch() {
        val ogttEngine = engineFor(
            testKey = "ogtt_75g_2h_plasma_glucose",
            measurementContextJson = """
                {
                  "pretestFastingHoursMin": 10,
                  "pretestFastingHoursMax": 14,
                  "glucoseLoadGrams": 75,
                  "minutesAfterLoad": 120,
                  "ordinaryMealResultAllowed": false
                }
            """.trimIndent()
        )

        val result = ogttEngine.evaluate(
            input(
                testKey = "ogtt_75g_2h_plasma_glucose",
                measurementContext = ClinicalMeasurementContext(
                    fastingHours = 9,
                    glucoseLoadGrams = null,
                    minutesAfterLoad = 120,
                    ordinaryMealResult = false
                )
            )
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.INPUT_CONFIRMATION_REQUIRED, result.code)
        assertEquals("measurementContext.glucoseLoadGrams", result.field)
    }

    @Test
    fun requestsConfirmationForEachMissingOgttCondition() {
        val ogttEngine = engineFor(
            testKey = "ogtt_75g_2h_plasma_glucose",
            measurementContextJson = """
                {
                  "pretestFastingHoursMin": 10,
                  "pretestFastingHoursMax": 14,
                  "glucoseLoadGrams": 75,
                  "minutesAfterLoad": 120,
                  "ordinaryMealResultAllowed": false
                }
            """.trimIndent()
        )
        val valid = ClinicalMeasurementContext(
            fastingHours = 10,
            glucoseLoadGrams = 75,
            minutesAfterLoad = 120,
            ordinaryMealResult = false
        )
        val cases = listOf(
            valid.copy(fastingHours = null) to "measurementContext.fastingHours",
            valid.copy(glucoseLoadGrams = null) to "measurementContext.glucoseLoadGrams",
            valid.copy(minutesAfterLoad = null) to "measurementContext.minutesAfterLoad",
            valid.copy(ordinaryMealResult = null) to "measurementContext.ordinaryMealResult"
        )

        cases.forEach { (measurementContext, expectedField) ->
            val result = ogttEngine.evaluate(
                input(
                    testKey = "ogtt_75g_2h_plasma_glucose",
                    measurementContext = measurementContext
                )
            ).requireRejected()

            assertEquals(ClinicalEvaluationErrorCode.INPUT_CONFIRMATION_REQUIRED, result.code)
            assertEquals(expectedField, result.field)
        }
    }

    @Test
    fun rejectsEachMismatchedOgttCondition() {
        val ogttEngine = engineFor(
            testKey = "ogtt_75g_2h_plasma_glucose",
            measurementContextJson = """
                {
                  "pretestFastingHoursMin": 10,
                  "pretestFastingHoursMax": 14,
                  "glucoseLoadGrams": 75,
                  "minutesAfterLoad": 120,
                  "ordinaryMealResultAllowed": false
                }
            """.trimIndent()
        )
        val valid = ClinicalMeasurementContext(
            fastingHours = 10,
            glucoseLoadGrams = 75,
            minutesAfterLoad = 120,
            ordinaryMealResult = false
        )
        val cases = listOf(
            valid.copy(fastingHours = 9) to "measurementContext.fastingHours",
            valid.copy(fastingHours = 15) to "measurementContext.fastingHours",
            valid.copy(glucoseLoadGrams = 50) to "measurementContext.glucoseLoadGrams",
            valid.copy(minutesAfterLoad = 90) to "measurementContext.minutesAfterLoad",
            valid.copy(ordinaryMealResult = true) to "measurementContext.ordinaryMealResult"
        )

        cases.forEach { (measurementContext, expectedField) ->
            val result = ogttEngine.evaluate(
                input(
                    testKey = "ogtt_75g_2h_plasma_glucose",
                    measurementContext = measurementContext
                )
            ).requireRejected()

            assertEquals(ClinicalEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT, result.code)
            assertEquals(expectedField, result.field)
        }
    }

    @Test
    fun requiresAndValidatesStandardizedHba1cAssay() {
        val hba1cEngine = engineFor(
            testKey = "hba1c",
            unit = "%",
            measurementContextJson = """{"standardizedAssayRequired": true}"""
        )

        val missing = hba1cEngine.evaluate(
            input(
                testKey = "hba1c",
                unit = "%",
                measurementContext = ClinicalMeasurementContext()
            )
        ).requireRejected()
        val unsupported = hba1cEngine.evaluate(
            input(
                testKey = "hba1c",
                unit = "%",
                measurementContext = ClinicalMeasurementContext(standardizedAssay = false)
            )
        ).requireRejected()

        assertEquals(ClinicalEvaluationErrorCode.INPUT_CONFIRMATION_REQUIRED, missing.code)
        assertEquals("measurementContext.standardizedAssay", missing.field)
        assertEquals(ClinicalEvaluationErrorCode.UNSUPPORTED_MEASUREMENT_CONTEXT, unsupported.code)
        assertEquals("measurementContext.standardizedAssay", unsupported.field)
    }

    @Test
    fun selectsRulesUsingExactInclusiveBoundaries() {
        val cases = listOf(
            99.0 to "FPG-NORMAL",
            100.0 to "FPG-PREDIABETES",
            125.0 to "FPG-PREDIABETES",
            126.0 to "FPG-DIABETES"
        )

        cases.forEach { (value, expectedRuleId) ->
            val result = engine.evaluate(input(value = value)).requireEvaluated()
            assertEquals(expectedRuleId, result.matchedRuleId)
        }
    }

    @Test
    fun returnsRuleSourceLabelsAndSafetyPolicyWithoutReferenceNumberDuplication() {
        val original = input(value = 126.0)
        val result = engine.evaluate(original).requireEvaluated()

        assertEquals(original, result.input)
        assertEquals("DIABETES_DIAGNOSTIC_CRITERION", result.resultCode)
        assertEquals("당뇨병 진단기준", result.clinicalLabel)
        assertEquals("당뇨병 진단기준에 해당하는 수치", result.displayLabel)
        assertEquals("FPG-DIABETES", result.matchedRuleId)
        assertEquals(listOf("SOURCE-1"), result.sourceIds)
        assertEquals(ClinicalSafetyNoticeCode.SINGLE_RESULT_NOT_DIAGNOSIS, result.safetyNoticeCode)
        assertEquals(
            "이 결과는 진료지침 기반의 참고 설명이며, 단일 검사 결과만으로 확진할 수 없습니다. 의료기관의 확인이 필요합니다.",
            result.safetyMessage
        )
        assertEquals(true, result.medicalReviewRequired)
        assertEquals(false, result.safetyMessage.contains("당뇨병 확진"))
        assertEquals(false, result.displayLabel.contains("당뇨병 확진"))
    }

    @Test
    fun returnsEqualResultsForEqualInputs() {
        val original = input(value = 100.0)

        assertEquals(engine.evaluate(original), engine.evaluate(original))
    }

    @Test
    fun ignoresObservedFieldsThatTheSelectedTestDoesNotRequire() {
        val result = engine.evaluate(
            input(
                value = 100.0,
                measurementContext = ClinicalMeasurementContext(
                    fastingHours = 8,
                    standardizedAssay = false
                )
            )
        ).requireEvaluated()

        assertEquals("FPG-PREDIABETES", result.matchedRuleId)
    }

    private fun engineFor(
        testKey: String,
        unit: String = "mg/dL",
        measurementContextJson: String
    ): ClinicalRuleEngine {
        val test = diagnosticTestJson(
            testKey = testKey,
            unit = unit,
            measurementContextJson = measurementContextJson
        )
        return ClinicalRuleEngine(
            DiagnosticReferenceRepository.fromJson(validDiagnosticDatasetJson(testsJson = test))
        )
    }

    private fun input(
        testKey: String = "fasting_plasma_glucose",
        value: Double = 100.0,
        unit: String = "mg/dL",
        measurementContext: ClinicalMeasurementContext = ClinicalMeasurementContext(fastingHours = 8)
    ) = ClinicalMeasurementInput(testKey, value, unit, measurementContext)

    private fun ClinicalEvaluation.requireRejected(): ClinicalEvaluation.Rejected =
        this as ClinicalEvaluation.Rejected

    private fun ClinicalEvaluation.requireEvaluated(): ClinicalEvaluation.Evaluated =
        this as ClinicalEvaluation.Evaluated
}
