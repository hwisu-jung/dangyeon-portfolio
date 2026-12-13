package com.example.data.clinical.reference.common

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class DatasetActivationState { ACTIVE_MVP, PRESERVED_FUTURE, EXCLUDED }

@Serializable
enum class ReferenceDomain {
    SELF_MONITORING_CAPILLARY_GLUCOSE,
    CONTINUOUS_GLUCOSE_MONITORING,
    CONTEXTUAL_SELF_MANAGEMENT_GUIDANCE
}

@Serializable
enum class ReferencePurpose {
    GLYCEMIC_MANAGEMENT,
    CGM_AGGREGATE_INTERPRETATION,
    CONTEXTUAL_ACTION_SELECTION
}

@Serializable
data class ReferenceCatalogDocument(
    val catalogVersion: Int,
    val catalogId: String,
    val sources: List<ReferenceSource>,
    val datasets: List<ReferenceDatasetDescriptor>
)

@Serializable
data class ReferenceSource(
    val sourceId: String,
    val documentTitle: String,
    val publisher: String,
    val edition: String,
    val publishedYear: Int,
    val sourceUrl: String,
    val sha256: String
)

@Serializable
data class ReferenceDatasetDescriptor(
    val datasetId: String,
    val assetPath: String,
    val activationState: DatasetActivationState,
    val domain: ReferenceDomain,
    val purpose: ReferencePurpose,
    val evidenceIds: List<String>
)

@Serializable
data class Population(
    val ageGroup: AgeGroup,
    val diagnosis: Diagnosis,
    val pregnancyStatus: PregnancyStatus,
    val riskGroup: RiskGroup? = null
)

@Serializable
enum class AgeGroup { ADULT, AGE_UNSPECIFIED }

@Serializable
enum class Diagnosis { TYPE_1_DIABETES, TYPE_2_DIABETES, TYPE_1_OR_TYPE_2_DIABETES, DIAGNOSED_DIABETES }

@Serializable
enum class PregnancyStatus { NOT_PREGNANT, PREGNANCY_STATUS_UNSPECIFIED }

@Serializable
enum class RiskGroup {
    GENERAL, MIXED_BY_RULE, MIXED_BY_GUIDANCE, HIGH_RISK_OR_OLDER_ADULT, HIGH_HYPOGLYCEMIA_RISK
}

@Serializable
data class NumericRange(
    val min: Double?,
    val minInclusive: Boolean,
    val max: Double?,
    val maxInclusive: Boolean
)

@Serializable
data class SourceLocation(
    val pdfPage: Int,
    val printedPage: Int,
    val section: String? = null,
    val table: String? = null
)

@Serializable
data class SelfMonitoringDataset(
    val datasetId: String,
    val activationState: DatasetActivationState,
    val domain: ReferenceDomain,
    val purpose: ReferencePurpose,
    val evidenceIds: List<String>,
    val measurement: JsonObject,
    val populationVariants: List<SelfMonitoringPopulationVariant>
)

@Serializable
data class SelfMonitoringPopulationVariant(
    val variantId: String,
    val population: Population,
    val evidenceIds: List<String>,
    val individualizationNotice: String,
    val measurementContextGuidance: List<MeasurementContextGuidance>,
    val ruleBindings: SelfMonitoringRuleBindings,
    val rules: List<SelfMonitoringRule>
)

@Serializable
data class SelfMonitoringRuleBindings(
    val fastingTargetRuleId: String?,
    val premealTargetRuleId: String,
    val postmeal2hPreferredTargetRuleId: String,
    val postmeal2hAcceptableTargetRuleId: String?,
    val hypoglycemiaLevel2RuleId: String,
    val hypoglycemiaLevel1RuleId: String
)

@Serializable
data class MeasurementContextGuidance(
    val measurementContext: MeasurementContext,
    val guidanceType: MeasurementContextGuidanceType,
    val population: Population,
    val evidenceIds: List<String>,
    val evidenceSummary: String
)

@Serializable
enum class MeasurementContext { FASTING, PREMEAL, POSTMEAL_2H, ANY_SUPPORTED_CONTEXT }

@Serializable
enum class MeasurementContextGuidanceType { MEASUREMENT_TIME_GUIDANCE_ONLY }

@Serializable
enum class SelfMonitoringRuleType { TARGET_COMPARISON, SAFETY_ASSESSMENT }

@Serializable
data class SelfMonitoringRule(
    val ruleId: String,
    val displayLabel: String,
    val ruleType: SelfMonitoringRuleType,
    val population: Population,
    val measurementContext: MeasurementContext,
    val threshold: NumericRange,
    val outcomes: JsonObject? = null,
    val outcome: String? = null,
    val timingAnchor: TimingAnchor? = null,
    val sourceIds: List<String>,
    val evidenceIds: List<String>,
    val sourceLocation: SourceLocation,
    val conditionSourceLocation: SourceLocation? = null,
    val boundaryEncoding: String? = null,
    val sourceValueProvenance: SourceValueProvenance? = null
)

@Serializable
data class SourceValueProvenance(
    val sourceUnit: String,
    val sourceMin: Double,
    val sourceMax: Double,
    val canonicalUnit: String,
    val canonicalizationMethod: CanonicalizationMethod,
    val conversionFactor: String? = null,
    val precisionNote: String
)

@Serializable
enum class CanonicalizationMethod { SOURCE_PUBLISHED_EQUIVALENT }

@Serializable
enum class TimingAnchor { MEAL_START }

@Serializable
data class CgmDataset(
    val datasetId: String,
    val activationState: DatasetActivationState,
    val domain: ReferenceDomain,
    val purpose: ReferencePurpose,
    val population: Population,
    val measurement: JsonObject,
    val evidenceIds: List<String>,
    val rules: List<CgmRule>
)

@Serializable
data class CgmRule(
    val ruleId: String,
    val metric: CgmMetric,
    val population: Population,
    val glucoseThreshold: NumericRange,
    val targetPercent: TargetPercent,
    val sourceIds: List<String>,
    val evidenceIds: List<String>,
    val sourceLocation: SourceLocation
)

@Serializable
enum class CgmMetric {
    TIME_ABOVE_RANGE_LEVEL_2_PERCENT, TIME_ABOVE_RANGE_LEVEL_1_PERCENT,
    TIME_IN_RANGE_PERCENT, TIME_BELOW_RANGE_LEVEL_1_PERCENT, TIME_BELOW_RANGE_LEVEL_2_PERCENT
}

@Serializable
data class TargetPercent(val operator: TargetPercentOperator, val value: Double)

@Serializable
enum class TargetPercentOperator { LESS_THAN, GREATER_THAN }

@Serializable
data class ContextualGuidanceDataset(
    val datasetId: String,
    val activationState: DatasetActivationState,
    val domain: ReferenceDomain,
    val purpose: ReferencePurpose,
    val population: Population,
    val evidenceIds: List<String>,
    val guidance: List<ContextualGuidance>
)

@Serializable
data class ContextualGuidance(
    val guidanceId: String,
    val guidanceType: GuidanceType,
    val population: Population,
    val requiredInputs: List<RequiredInput>,
    val conditions: JsonObject,
    val glucoseThreshold: NumericRange? = null,
    val approvedFacts: JsonObject,
    val sourceIds: List<String>,
    val evidenceIds: List<String>,
    val sourceLocation: SourceLocation,
    val boundaryInterpretation: String? = null,
    val exclusionNote: String? = null
)

@Serializable
enum class GuidanceType { HYPOGLYCEMIA_MANAGEMENT, PRE_EXERCISE }

@Serializable
enum class RequiredInput {
    CONSCIOUSNESS_STATUS, INSULIN_OR_SECRETAGOGUE_USE, RECOVERY_STATUS, INSULIN_USE,
    HIGH_HYPOGLYCEMIA_RISK, EXERCISE_DURATION, EXERCISE_INTENSITY, INSULIN_ACTION_STATUS,
    EXERCISE_TYPE, EXERCISE_CONTEXT_CONFIRMED, KETONE_STATUS
}

data class ReferenceCatalog(
    val document: ReferenceCatalogDocument,
    val selfMonitoring: SelfMonitoringDataset,
    val cgm: CgmDataset,
    val contextualGuidance: ContextualGuidanceDataset
)

enum class ReferenceLookupFailureCode { NOT_FOUND, DOMAIN_MISMATCH, INACTIVE_DATASET_ACCESS }

sealed interface ReferenceLookupResult<out T> {
    data class Found<T>(val value: T) : ReferenceLookupResult<T>
    data class NotFound(val requestedId: String) : ReferenceLookupResult<Nothing>
    data class DomainFailure(val requestedId: String, val code: ReferenceLookupFailureCode = ReferenceLookupFailureCode.DOMAIN_MISMATCH) : ReferenceLookupResult<Nothing>
}
