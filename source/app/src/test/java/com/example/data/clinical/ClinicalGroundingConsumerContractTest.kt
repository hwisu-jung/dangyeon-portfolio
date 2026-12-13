package com.example.data.clinical

import com.example.data.clinical.qa.ClinicalGroundingAdversarialFixtures
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.report.ClinicalGroundingResult
import com.example.data.clinical.report.GroundingReasonCode
import com.example.data.clinical.report.GroundingViolation
import com.example.data.clinical.report.GroundingViolationCode
import com.example.data.clinical.report.GroundingViolationValue
import com.example.data.clinical.report.ValidatedClinicalReport
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClinicalGroundingConsumerContractTest {
    @Test
    fun generationConsumerHandlesEveryPreGenerationState() {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()

        assertEquals(
            listOf("generate", "input_required", "unsupported", "blocked"),
            listOf(
                generationState(ClinicalGroundingResult.Ready(scenario.request.context, scenario.request)),
                generationState(
                    ClinicalGroundingResult.InputRequired(
                        missingInputs = listOf(RequiredInput.EXERCISE_TYPE),
                        reasonCode = GroundingReasonCode.MISSING_REQUIRED_INPUT
                    )
                ),
                generationState(ClinicalGroundingResult.Unsupported(GroundingReasonCode.INVALID_INPUT)),
                generationState(
                    ClinicalGroundingResult.Blocked(
                        violations = listOf(
                            GroundingViolation(
                                code = GroundingViolationCode.CLASSIFICATION_MISMATCH,
                                field = "clinicalAssertions.evaluation.targetComparison",
                                aiValue = GroundingViolationValue.absent(),
                                approvedValue = GroundingViolationValue.absent(),
                                message = "classification mismatch"
                            )
                        )
                    )
                )
            )
        )
    }

    @Test
    fun displayConsumerHandlesPassAndBlock() {
        val scenario = ClinicalGroundingAdversarialFixtures.canonical()
        val pass = scenario.validate()
        val attack = ClinicalGroundingAdversarialFixtures.allAttacks().first()
        val block = scenario.validate(attack.mutate(scenario.report))

        assertEquals("report", displayState(pass))
        assertEquals("blocked", displayState(block))
    }

    private fun generationState(result: ClinicalGroundingResult): String = when (result) {
        is ClinicalGroundingResult.Ready -> "generate"
        is ClinicalGroundingResult.InputRequired -> "input_required"
        is ClinicalGroundingResult.Unsupported -> "unsupported"
        is ClinicalGroundingResult.Blocked -> "blocked"
    }

    private fun displayState(result: ValidatedClinicalReport): String =
        if (result.safeToDisplay && result.report != null) "report" else "blocked"
}
