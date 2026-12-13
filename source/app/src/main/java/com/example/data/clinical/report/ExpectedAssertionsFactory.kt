package com.example.data.clinical.report

class ExpectedAssertionsFactory {
    fun create(context: GroundedClinicalContext) = GeminiClinicalAssertions(
        contractVersion = context.contractVersion,
        measurement = context.measurement,
        evaluation = context.evaluation,
        guidance = context.guidance,
        sourceCitations = context.sourceCitations
    )
}
