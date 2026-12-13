package com.example.data.clinical.diagnostic

import kotlinx.serialization.Serializable

@Serializable
data class DiagnosticReferenceDataset(
    val schemaVersion: String,
    val datasetId: String,
    val datasetType: String,
    val language: String,
    val verificationStatus: String,
    val verificationMethod: String,
    val independentSecondReview: Boolean,
    val preparedBy: String,
    val preparedAt: String,
    val verifiedBy: List<String>,
    val verifiedAt: String?,
    val scope: DiagnosticScope,
    val sources: List<DiagnosticSource>,
    val tests: List<DiagnosticTest>,
    val confirmationPolicy: DiagnosticConfirmationPolicy
)

@Serializable
data class DiagnosticScope(val population: String, val intendedUse: String, val excludedUses: List<String>)

@Serializable
data class DiagnosticSource(
    val sourceId: String, val publisher: String, val documentTitle: String, val edition: String,
    val chapter: String, val section: String, val table: String, val printedPage: Int,
    val pdfPageNumber: Int, val pdfPageIndex: Int, val spreadSide: String, val sourceUrl: String,
    val evidenceSummary: String
)

@Serializable
data class DiagnosticTest(
    val testKey: String, val displayName: String, val aliases: List<String>, val specimen: String,
    val unit: String, val measurementContext: DiagnosticMeasurementContext, val rules: List<DiagnosticRule>
)

@Serializable
data class DiagnosticMeasurementContext(
    val fastingHoursMin: Int? = null, val pretestFastingHoursMin: Int? = null,
    val pretestFastingHoursMax: Int? = null, val glucoseLoadGrams: Int? = null,
    val minutesAfterLoad: Int? = null, val ordinaryMealResultAllowed: Boolean? = null,
    val standardizedAssayRequired: Boolean? = null
)

@Serializable
data class DiagnosticRule(
    val ruleId: String, val range: DiagnosticRange, val resultCode: String,
    val clinicalLabel: String, val displayLabel: String, val evidenceType: String,
    val sourceIds: List<String>
)

@Serializable
data class DiagnosticRange(val min: Double?, val minInclusive: Boolean, val max: Double?, val maxInclusive: Boolean)

@Serializable
data class DiagnosticConfirmationPolicy(
    val singleResultCanConfirmDiagnosis: Boolean, val singleResultDisplayTerm: String,
    val forbiddenSingleResultTerm: String, val repeatTestOnDifferentDay: Boolean,
    val sameDayAtLeastTwoCriteriaSatisfiedCanConfirm: Boolean, val medicalReviewRequired: Boolean
)
