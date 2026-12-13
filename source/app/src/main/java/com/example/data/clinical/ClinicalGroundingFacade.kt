package com.example.data.clinical

import com.example.data.clinical.evaluation.ContextualGuidanceInput
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.report.ClinicalGroundingResult
import com.example.data.clinical.report.GeminiStructuredReport
import com.example.data.clinical.report.GroundedClinicalContext
import com.example.data.clinical.report.ValidatedClinicalReport
import kotlinx.serialization.Serializable

@Serializable
data class ClinicalGroundingInput(
    val measurement: SelfMonitoringMeasurementInput,
    val guidance: ContextualGuidanceInput? = null
)

interface ClinicalGroundingFacade {
    fun evaluate(input: ClinicalGroundingInput): ClinicalGroundingResult

    fun validateReport(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport
    ): ValidatedClinicalReport
}
