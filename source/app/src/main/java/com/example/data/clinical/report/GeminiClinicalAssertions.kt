package com.example.data.clinical.report

import com.example.data.clinical.reference.common.SourceLocation
import kotlinx.serialization.Serializable

@Serializable
enum class CitationOwnerType { RULE, GUIDANCE }

@Serializable
data class GroundedSourceCitation(
    val citationId: String,
    val ownerType: CitationOwnerType,
    val ownerId: String,
    val sourceId: String,
    val location: SourceLocation
) {
    init {
        require(citationId.isNotBlank()) { "Grounded source citations require a citation ID." }
        require(ownerId.isNotBlank()) { "Grounded source citations require an owner ID." }
        require(sourceId.isNotBlank()) { "Grounded source citations require a source ID." }
        require(location.pdfPage >= 1) { "Grounded source citation PDF pages must be positive." }
        require(location.printedPage >= 1) { "Grounded source citation printed pages must be positive." }
    }
}

@Serializable
data class GeminiClinicalAssertions(
    val contractVersion: String,
    val measurement: GroundedMeasurement,
    val evaluation: GroundedSelfMonitoringEvaluation,
    val guidance: List<GroundedAppliedGuidance>,
    val sourceCitations: List<GroundedSourceCitation>
)
