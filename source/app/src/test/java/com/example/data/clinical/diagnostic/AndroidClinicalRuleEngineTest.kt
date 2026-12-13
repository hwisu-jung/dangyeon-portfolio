package com.example.data.clinical.diagnostic

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AndroidClinicalRuleEngineTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val engine = ClinicalRuleEngine(AndroidDiagnosticAssetLoader(context).load())

    @Test
    fun evaluatesFastingPlasmaGlucoseBoundaries() {
        assertRules(
            testKey = "fasting_plasma_glucose",
            unit = "mg/dL",
            measurementContext = ClinicalMeasurementContext(fastingHours = 8),
            cases = listOf(
                99.0 to "FPG-NORMAL",
                100.0 to "FPG-PREDIABETES-IFG",
                125.0 to "FPG-PREDIABETES-IFG",
                126.0 to "FPG-DIABETES"
            )
        )
    }

    @Test
    fun evaluatesOgttBoundariesOnlyWithConfirmed75GramTwoHourContext() {
        assertRules(
            testKey = "ogtt_75g_2h_plasma_glucose",
            unit = "mg/dL",
            measurementContext = ClinicalMeasurementContext(
                fastingHours = 10,
                glucoseLoadGrams = 75,
                minutesAfterLoad = 120,
                ordinaryMealResult = false
            ),
            cases = listOf(
                139.0 to "OGTT2H-NORMAL",
                140.0 to "OGTT2H-PREDIABETES-IGT",
                199.0 to "OGTT2H-PREDIABETES-IGT",
                200.0 to "OGTT2H-DIABETES"
            )
        )
    }

    @Test
    fun evaluatesHba1cBoundariesOnlyWithStandardizedAssay() {
        assertRules(
            testKey = "hba1c",
            unit = "%",
            measurementContext = ClinicalMeasurementContext(standardizedAssay = true),
            cases = listOf(
                5.6 to "HBA1C-BELOW-PREDIABETES",
                5.7 to "HBA1C-PREDIABETES",
                6.4 to "HBA1C-PREDIABETES",
                6.5 to "HBA1C-DIABETES"
            )
        )
    }

    private fun assertRules(
        testKey: String,
        unit: String,
        measurementContext: ClinicalMeasurementContext,
        cases: List<Pair<Double, String>>
    ) {
        cases.forEach { (value, expectedRuleId) ->
            val result = engine.evaluate(
                ClinicalMeasurementInput(testKey, value, unit, measurementContext)
            ) as ClinicalEvaluation.Evaluated

            assertEquals("value=$value", expectedRuleId, result.matchedRuleId)
            assertEquals(listOf("KDA2025-T1-1-1"), result.sourceIds)
        }
    }
}
