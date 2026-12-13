package com.example.data.clinical.reference.common

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class ReferenceIntegrityViolationCode {
    MALFORMED_REFERENCE,
    DUPLICATE_DATASET_ID,
    DUPLICATE_RULE_ID,
    DUPLICATE_GUIDANCE_ID,
    DUPLICATE_SOURCE_ID,
    BROKEN_DATASET_LINKAGE,
    BROKEN_SOURCE_REFERENCE,
    INVALID_RANGE
}

data class ReferenceIntegrityViolation(
    val code: ReferenceIntegrityViolationCode,
    val path: String,
    val message: String
)

class ReferenceCatalogIntegrityException(
    val violations: List<ReferenceIntegrityViolation>,
    cause: Throwable? = null
) : IllegalArgumentException(
    violations.joinToString("; ") { "${it.code}@${it.path}: ${it.message}" },
    cause
)

object ReferenceIntegrityValidator {
    fun validate(catalog: ReferenceCatalog) {
        val violations = buildList {
            validateIdentifiers(catalog, this)
            validateActivationPolicy(catalog, this)
            validatePopulations(catalog, this)
            validateSelfMonitoringVariants(catalog.selfMonitoring, this)
            validateDatasetLinkage(catalog, this)
            validateSourceReferences(catalog, this)
            validateEvidenceReferences(catalog, this)
            validateRequiredContent(catalog, this)
            validateRanges(catalog, this)
        }
        if (violations.isNotEmpty()) throw ReferenceCatalogIntegrityException(violations)
    }

    private fun validateActivationPolicy(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        if (catalog.document.catalogVersion != 2) {
            violations += violation(
                ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE,
                "$.catalogVersion",
                "Self-monitoring population variants require catalogVersion 2"
            )
        }
        val activeDatasetIds = catalog.document.datasets.filter { it.activationState == DatasetActivationState.ACTIVE_MVP }.map { it.datasetId }.toSet()
        if (activeDatasetIds != setOf(SELF_MONITORING_DATASET_ID) ||
            catalog.selfMonitoring.activationState != DatasetActivationState.ACTIVE_MVP ||
            catalog.cgm.activationState == DatasetActivationState.ACTIVE_MVP ||
            catalog.contextualGuidance.activationState == DatasetActivationState.ACTIVE_MVP
        ) {
            violations += violation(
                ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE,
                "$.datasets.activationState",
                "Only self_monitoring_glucose may be ACTIVE_MVP"
            )
        }
    }

    private fun validateRequiredContent(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        requireNonEmpty(catalog.document.sources, "$.sources", "sources", violations)
        requireNonEmpty(catalog.document.datasets, "$.datasets", "datasets", violations)
        catalog.document.datasets.forEach { requireNonEmpty(it.evidenceIds, "$.datasets[datasetId=${it.datasetId}].evidenceIds", "evidenceIds", violations) }
        requireNonEmpty(catalog.selfMonitoring.evidenceIds, "$.selfMonitoring.evidenceIds", "evidenceIds", violations)
        requireNonEmpty(catalog.cgm.evidenceIds, "$.cgm.evidenceIds", "evidenceIds", violations)
        requireNonEmpty(catalog.contextualGuidance.evidenceIds, "$.contextualGuidance.evidenceIds", "evidenceIds", violations)
        requireNonEmpty(catalog.selfMonitoring.populationVariants, "$.selfMonitoring.populationVariants", "populationVariants", violations)
        requireNonEmpty(catalog.cgm.rules, "$.cgm.rules", "rules", violations)
        requireNonEmpty(catalog.contextualGuidance.guidance, "$.guidance", "guidance", violations)
        catalog.selfMonitoring.populationVariants.forEach { variant ->
            val variantPath = "$.selfMonitoring.populationVariants[variantId=${variant.variantId}]"
            if (variant.individualizationNotice.isBlank()) {
                violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$variantPath.individualizationNotice", "individualizationNotice must not be blank")
            }
            requireNonEmpty(variant.evidenceIds, "$variantPath.evidenceIds", "evidenceIds", violations)
            requireNonEmpty(variant.rules, "$variantPath.rules", "rules", violations)
            variant.measurementContextGuidance.forEach {
                requireNonEmpty(it.evidenceIds, "$variantPath.measurementContextGuidance[context=${it.measurementContext}].evidenceIds", "evidenceIds", violations)
            }
            variant.rules.forEach {
                requireNonEmpty(it.evidenceIds, "$variantPath.rules[ruleId=${it.ruleId}].evidenceIds", "evidenceIds", violations)
            }
        }
        catalog.cgm.rules.forEach {
            requireNonEmpty(it.evidenceIds, "$.cgm.rules[ruleId=${it.ruleId}].evidenceIds", "evidenceIds", violations)
        }
        catalog.contextualGuidance.guidance.forEach {
            requireNonEmpty(it.evidenceIds, "$.guidance[guidanceId=${it.guidanceId}].evidenceIds", "evidenceIds", violations)
            requireNonEmpty(it.requiredInputs, "$.guidance[guidanceId=${it.guidanceId}].requiredInputs", "requiredInputs", violations)
            if (it.conditions.isEmpty()) violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$.guidance[guidanceId=${it.guidanceId}].conditions", "conditions must not be empty")
            if (it.approvedFacts.isEmpty()) violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$.guidance[guidanceId=${it.guidanceId}].approvedFacts", "approvedFacts must not be empty")
        }
    }

    private fun requireNonEmpty(
        values: Collection<*>,
        path: String,
        label: String,
        violations: MutableList<ReferenceIntegrityViolation>
    ) {
        if (values.isEmpty()) violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "$label must not be empty")
    }

    private fun validateSelfMonitoringVariants(
        dataset: SelfMonitoringDataset,
        violations: MutableList<ReferenceIntegrityViolation>
    ) {
        duplicateIds(dataset.populationVariants.map { it.variantId }).forEach {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$.selfMonitoring.populationVariants[variantId=$it]", "variantId is duplicated: $it")
        }
        val populationKeys = dataset.populationVariants.map {
            "${it.population.ageGroup}|${it.population.diagnosis}|${it.population.pregnancyStatus}|${it.population.riskGroup}"
        }
        duplicateIds(populationKeys).forEach {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$.selfMonitoring.populationVariants", "population tuple is duplicated: $it")
        }
        dataset.populationVariants.forEach { variant ->
            val path = "$.selfMonitoring.populationVariants[variantId=${variant.variantId}]"
            val canonicalUnit = (dataset.measurement["unit"] as? JsonPrimitive)?.content
            if (variant.variantId.isBlank()) {
                violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$path.variantId", "variantId must not be blank")
            }
            val rulesById = variant.rules.associateBy { it.ruleId }
            val bindings = variant.ruleBindings
            validateBoundRule(rulesById, bindings.fastingTargetRuleId, SelfMonitoringRuleType.TARGET_COMPARISON, MeasurementContext.FASTING, "$path.ruleBindings.fastingTargetRuleId", variant.population, violations, variant.population.diagnosis == Diagnosis.TYPE_1_DIABETES)
            validateBoundRule(rulesById, bindings.premealTargetRuleId, SelfMonitoringRuleType.TARGET_COMPARISON, MeasurementContext.PREMEAL, "$path.ruleBindings.premealTargetRuleId", variant.population, violations, false)
            validateBoundRule(rulesById, bindings.postmeal2hPreferredTargetRuleId, SelfMonitoringRuleType.TARGET_COMPARISON, MeasurementContext.POSTMEAL_2H, "$path.ruleBindings.postmeal2hPreferredTargetRuleId", variant.population, violations, false)
            validateBoundRule(rulesById, bindings.postmeal2hAcceptableTargetRuleId, SelfMonitoringRuleType.TARGET_COMPARISON, MeasurementContext.POSTMEAL_2H, "$path.ruleBindings.postmeal2hAcceptableTargetRuleId", variant.population, violations, variant.population.diagnosis == Diagnosis.TYPE_1_DIABETES)
            validateBoundRule(rulesById, bindings.hypoglycemiaLevel2RuleId, SelfMonitoringRuleType.SAFETY_ASSESSMENT, MeasurementContext.ANY_SUPPORTED_CONTEXT, "$path.ruleBindings.hypoglycemiaLevel2RuleId", variant.population, violations, false)
            validateBoundRule(rulesById, bindings.hypoglycemiaLevel1RuleId, SelfMonitoringRuleType.SAFETY_ASSESSMENT, MeasurementContext.ANY_SUPPORTED_CONTEXT, "$path.ruleBindings.hypoglycemiaLevel1RuleId", variant.population, violations, false)
            if (variant.population.diagnosis == Diagnosis.TYPE_1_DIABETES && bindings.fastingTargetRuleId != null) {
                violations += violation(
                    ReferenceIntegrityViolationCode.MALFORMED_REFERENCE,
                    "$path.ruleBindings.fastingTargetRuleId",
                    "Type 1 fasting must preserve its NO_ACTIVE_TARGET behavior"
                )
            }
            validateVariantPartitions(variant, rulesById, path, violations)
            variant.rules.forEach { rule ->
                val rulePath = "$path.rules[ruleId=${rule.ruleId}]"
                val locations = listOfNotNull(rule.sourceLocation, rule.conditionSourceLocation)
                locations.forEach { location ->
                    if (location.pdfPage <= 0 || location.printedPage <= 0 ||
                        (location.section.isNullOrBlank() && location.table.isNullOrBlank())
                    ) {
                        violations += violation(ReferenceIntegrityViolationCode.BROKEN_SOURCE_REFERENCE, "$rulePath.sourceLocation", "Source location must contain positive pages and a section or table")
                    }
                }
                val requiresSourceValueProvenance =
                    variant.population.diagnosis == Diagnosis.TYPE_2_DIABETES &&
                        rule.ruleType == SelfMonitoringRuleType.TARGET_COMPARISON
                if (requiresSourceValueProvenance && rule.sourceValueProvenance == null) {
                    violations += violation(
                        ReferenceIntegrityViolationCode.MALFORMED_REFERENCE,
                        "$rulePath.sourceValueProvenance",
                        "Type 2 target rules require source-value provenance"
                    )
                }
                rule.sourceValueProvenance?.let { provenance ->
                    val expectedSourceMax = when (rule.threshold.max) {
                        144.0 -> 8.0
                        160.0 -> 9.0
                        else -> null
                    }
                    if (provenance.sourceUnit.isBlank() || provenance.canonicalUnit.isBlank() ||
                        !provenance.sourceMin.isFinite() || !provenance.sourceMax.isFinite() ||
                        provenance.sourceMin >= provenance.sourceMax ||
                        provenance.precisionNote.isBlank() ||
                        provenance.canonicalUnit != canonicalUnit ||
                        (requiresSourceValueProvenance && (
                            provenance.sourceUnit != "mmol/L" ||
                                provenance.sourceMin != 4.0 ||
                                provenance.sourceMax != expectedSourceMax ||
                                provenance.canonicalizationMethod != CanonicalizationMethod.SOURCE_PUBLISHED_EQUIVALENT ||
                                provenance.conversionFactor != null
                            ))
                    ) {
                        violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$rulePath.sourceValueProvenance", "Source-value provenance is incomplete")
                    }
                }
            }
        }
    }

    private fun validateBoundRule(
        rulesById: Map<String, SelfMonitoringRule>,
        ruleId: String?,
        expectedType: SelfMonitoringRuleType,
        expectedContext: MeasurementContext,
        path: String,
        population: Population,
        violations: MutableList<ReferenceIntegrityViolation>,
        nullableAllowed: Boolean
    ) {
        if (ruleId == null) {
            if (!nullableAllowed) {
                violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Required rule binding is missing")
            }
            return
        }
        val rule = rulesById[ruleId]
        if (rule == null) {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Rule binding does not resolve inside its population variant")
            return
        }
        if (rule.ruleType != expectedType || rule.measurementContext != expectedContext || rule.population != population) {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Rule binding has the wrong type, context, or population")
        }
        val expectedTimingAnchor = if (expectedContext == MeasurementContext.POSTMEAL_2H) TimingAnchor.MEAL_START else null
        if (rule.timingAnchor != expectedTimingAnchor) {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Rule binding has the wrong timing anchor")
        }
        if (expectedType == SelfMonitoringRuleType.SAFETY_ASSESSMENT && rule.outcome !in setOf("CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA", "HYPOGLYCEMIA_ALERT")) {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Safety rule binding has an unsupported outcome")
        }
    }

    private fun validateVariantPartitions(
        variant: SelfMonitoringPopulationVariant,
        rulesById: Map<String, SelfMonitoringRule>,
        path: String,
        violations: MutableList<ReferenceIntegrityViolation>
    ) {
        val level2 = rulesById[variant.ruleBindings.hypoglycemiaLevel2RuleId]
        val level1 = rulesById[variant.ruleBindings.hypoglycemiaLevel1RuleId]
        if (level2 != null && level1 != null &&
            (level2.threshold.max != level1.threshold.min ||
                level2.threshold.maxInclusive == level1.threshold.minInclusive)
        ) {
            violations += violation(
                ReferenceIntegrityViolationCode.INVALID_RANGE,
                "$path.rules",
                "Hypoglycemia safety thresholds must form a gap-free, non-overlapping partition"
            )
        }
        val preferred = rulesById[variant.ruleBindings.postmeal2hPreferredTargetRuleId]
        val acceptable = variant.ruleBindings.postmeal2hAcceptableTargetRuleId?.let(rulesById::get)
        if (variant.population.diagnosis == Diagnosis.TYPE_2_DIABETES && preferred != null && acceptable != null &&
            (preferred.threshold.min != acceptable.threshold.min ||
                preferred.threshold.max == null ||
                acceptable.threshold.max == null ||
                preferred.threshold.max >= acceptable.threshold.max)
        ) {
            violations += violation(
                ReferenceIntegrityViolationCode.INVALID_RANGE,
                "$path.rules",
                "Type 2 preferred and acceptable postmeal thresholds are not ordered"
            )
        }
    }

    private fun validatePopulations(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        catalog.selfMonitoring.populationVariants.forEach { variant ->
            val path = "$.selfMonitoring.populationVariants[variantId=${variant.variantId}]"
            val population = variant.population
            if (population.ageGroup != AgeGroup.ADULT ||
                population.pregnancyStatus != PregnancyStatus.NOT_PREGNANT ||
                population.diagnosis !in setOf(Diagnosis.TYPE_1_DIABETES, Diagnosis.TYPE_2_DIABETES) ||
                population.riskGroup != null
            ) {
                violations += violation(
                    ReferenceIntegrityViolationCode.MALFORMED_REFERENCE,
                    "$path.population",
                    "Active self-monitoring variants must be adult, non-pregnant, exact T1/T2, and have no riskGroup"
                )
            }
            variant.measurementContextGuidance.forEach {
                if (it.population != population) {
                    violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$path.measurementContextGuidance[context=${it.measurementContext}].population", "Guidance population must equal its variant population")
                }
            }
            variant.rules.forEach {
                if (it.population != population) {
                    violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$path.rules[ruleId=${it.ruleId}].population", "Rule population must equal its variant population")
                }
            }
        }
        validatePopulationRiskGroup(catalog.cgm.population, "$.cgm.population", violations)
        catalog.cgm.rules.forEach { validatePopulationRiskGroup(it.population, "$.cgm.rules[ruleId=${it.ruleId}].population", violations) }
        validatePopulationRiskGroup(catalog.contextualGuidance.population, "$.contextualGuidance.population", violations)
        catalog.contextualGuidance.guidance.forEach {
            validatePopulationRiskGroup(it.population, "$.guidance[guidanceId=${it.guidanceId}].population", violations)
        }
    }

    private fun validatePopulationRiskGroup(
        population: Population,
        path: String,
        violations: MutableList<ReferenceIntegrityViolation>
    ) {
        if (population.riskGroup == null) {
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "riskGroup is required for this population")
        }
    }

    private fun validateIdentifiers(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        duplicateIds(catalog.document.sources.map { it.sourceId }).forEach {
            violations += violation(ReferenceIntegrityViolationCode.DUPLICATE_SOURCE_ID, "$.sources[sourceId=$it]", "sourceId is duplicated: $it")
        }
        duplicateIds(catalog.document.datasets.map { it.datasetId }).forEach {
            violations += violation(ReferenceIntegrityViolationCode.DUPLICATE_DATASET_ID, "$.datasets[datasetId=$it]", "datasetId is duplicated: $it")
        }
        val selfMonitoringRules = catalog.selfMonitoring.populationVariants.flatMap { it.rules }
        duplicateIds(selfMonitoringRules.map { it.ruleId } + catalog.cgm.rules.map { it.ruleId }).forEach {
            violations += violation(ReferenceIntegrityViolationCode.DUPLICATE_RULE_ID, "$.rules[ruleId=$it]", "ruleId is duplicated: $it")
        }
        duplicateIds(catalog.contextualGuidance.guidance.map { it.guidanceId }).forEach {
            violations += violation(ReferenceIntegrityViolationCode.DUPLICATE_GUIDANCE_ID, "$.guidance[guidanceId=$it]", "guidanceId is duplicated: $it")
        }
        listOf(
            "$.catalogId" to catalog.document.catalogId,
            *catalog.document.sources.map { "$.sources[sourceId=${it.sourceId}].sourceId" to it.sourceId }.toTypedArray(),
            *catalog.document.datasets.map { "$.datasets[datasetId=${it.datasetId}].datasetId" to it.datasetId }.toTypedArray(),
            *selfMonitoringRules.map { "$.selfMonitoring.rules[ruleId=${it.ruleId}].ruleId" to it.ruleId }.toTypedArray(),
            *selfMonitoringRules.map { "$.selfMonitoring.rules[ruleId=${it.ruleId}].displayLabel" to it.displayLabel }.toTypedArray(),
            *catalog.cgm.rules.map { "$.cgm.rules[ruleId=${it.ruleId}].ruleId" to it.ruleId }.toTypedArray(),
            *catalog.contextualGuidance.guidance.map { "$.guidance[guidanceId=${it.guidanceId}].guidanceId" to it.guidanceId }.toTypedArray()
        ).filter { (_, value) -> value.isBlank() }.forEach { (path, _) ->
            violations += violation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, path, "Required identifier is blank")
        }
    }

    private fun validateDatasetLinkage(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        val descriptors = catalog.document.datasets.associateBy { it.datasetId }
        validateDataset(catalog.selfMonitoring, descriptors["self_monitoring_glucose"], "$.selfMonitoring", violations)
        validateDataset(catalog.cgm, descriptors["cgm_time_in_range"], "$.cgm", violations)
        validateDataset(catalog.contextualGuidance, descriptors["contextual_action_guidance"], "$.contextualGuidance", violations)
    }

    private fun validateDataset(
        dataset: Any,
        descriptor: ReferenceDatasetDescriptor?,
        path: String,
        violations: MutableList<ReferenceIntegrityViolation>
    ) {
        val actual = when (dataset) {
            is SelfMonitoringDataset -> DatasetMetadata(dataset.datasetId, dataset.activationState, dataset.domain, dataset.purpose, dataset.evidenceIds)
            is CgmDataset -> DatasetMetadata(dataset.datasetId, dataset.activationState, dataset.domain, dataset.purpose, dataset.evidenceIds)
            is ContextualGuidanceDataset -> DatasetMetadata(dataset.datasetId, dataset.activationState, dataset.domain, dataset.purpose, dataset.evidenceIds)
            else -> error("Unsupported reference dataset")
        }
        if (descriptor == null || descriptor.datasetId != actual.id || descriptor.activationState != actual.activationState ||
            descriptor.domain != actual.domain || descriptor.purpose != actual.purpose || descriptor.evidenceIds != actual.evidenceIds
        ) {
            violations += violation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE, path, "Dataset metadata does not match its catalog descriptor")
        }
    }

    private fun validateSourceReferences(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        val known = catalog.document.sources.map { it.sourceId }.toSet()
        val references = buildList {
            catalog.selfMonitoring.populationVariants.flatMap { it.rules }.forEach { add("$.selfMonitoring.rules[ruleId=${it.ruleId}].sourceIds" to it.sourceIds) }
            catalog.cgm.rules.forEach { add("$.cgm.rules[ruleId=${it.ruleId}].sourceIds" to it.sourceIds) }
            catalog.contextualGuidance.guidance.forEach { add("$.guidance[guidanceId=${it.guidanceId}].sourceIds" to it.sourceIds) }
        }
        references.filter { (_, sourceIds) -> sourceIds.isEmpty() || sourceIds.any { it !in known } }.forEach { (path, _) ->
            violations += violation(ReferenceIntegrityViolationCode.BROKEN_SOURCE_REFERENCE, path, "Source references must be non-empty and resolve in the catalog")
        }
    }

    private fun validateEvidenceReferences(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        val evidenceByDataset = catalog.document.datasets.associate { it.datasetId to it.evidenceIds.toSet() }
        val selfMonitoringEvidence = evidenceByDataset[SELF_MONITORING_DATASET_ID].orEmpty()
        val cgmEvidence = evidenceByDataset["cgm_time_in_range"].orEmpty()
        val guidanceEvidence = evidenceByDataset["contextual_action_guidance"].orEmpty()
        val references = buildList<Triple<String, List<String>, Set<String>>> {
            catalog.selfMonitoring.populationVariants.forEach { variant ->
                add(Triple("$.selfMonitoring.populationVariants[variantId=${variant.variantId}].evidenceIds", variant.evidenceIds, selfMonitoringEvidence))
                variant.measurementContextGuidance.forEach {
                    add(Triple("$.selfMonitoring.populationVariants[variantId=${variant.variantId}].measurementContextGuidance[context=${it.measurementContext}].evidenceIds", it.evidenceIds, selfMonitoringEvidence))
                }
                variant.rules.forEach {
                    add(Triple("$.selfMonitoring.rules[ruleId=${it.ruleId}].evidenceIds", it.evidenceIds, selfMonitoringEvidence))
                }
            }
            catalog.cgm.rules.forEach { add(Triple("$.cgm.rules[ruleId=${it.ruleId}].evidenceIds", it.evidenceIds, cgmEvidence)) }
            catalog.contextualGuidance.guidance.forEach {
                add(Triple("$.guidance[guidanceId=${it.guidanceId}].evidenceIds", it.evidenceIds, guidanceEvidence))
            }
        }
        references.filter { (_, evidenceIds, known) -> evidenceIds.isEmpty() || evidenceIds.any { it !in known } }
            .forEach { (path, _, _) ->
                violations += violation(
                    ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE,
                    path,
                    "Evidence references must be non-empty and resolve in the catalog evidence registry"
                )
            }
    }

    private fun validateRanges(catalog: ReferenceCatalog, violations: MutableList<ReferenceIntegrityViolation>) {
        catalog.selfMonitoring.populationVariants.flatMap { it.rules }.forEach { validateRange(it.threshold, "$.selfMonitoring.rules[ruleId=${it.ruleId}].threshold", violations) }
        catalog.cgm.rules.forEach { validateRange(it.glucoseThreshold, "$.cgm.rules[ruleId=${it.ruleId}].glucoseThreshold", violations) }
        catalog.contextualGuidance.guidance.forEach {
            it.glucoseThreshold?.let { range -> validateRange(range, "$.guidance[guidanceId=${it.guidanceId}].glucoseThreshold", violations) }
            validateNestedRanges(it.approvedFacts, "$.guidance[guidanceId=${it.guidanceId}].approvedFacts", violations)
        }
    }

    private fun validateNestedRanges(value: JsonElement, path: String, violations: MutableList<ReferenceIntegrityViolation>) {
        if (value !is JsonObject) return
        if ("min" in value || "max" in value) {
            val min = value["min"].asNumberOrNull()
            val max = value["max"].asNumberOrNull()
            val minInclusive = value["minInclusive"].asBooleanOrNull()
            val maxInclusive = value["maxInclusive"].asBooleanOrNull()
            if (minInclusive == null || maxInclusive == null || ("min" in value && min == null) || ("max" in value && max == null)) {
                violations += violation(ReferenceIntegrityViolationCode.INVALID_RANGE, path, "A numeric range must define numeric bounds and Boolean inclusivity")
            } else {
                validateRange(NumericRange(min, minInclusive, max, maxInclusive), path, violations)
            }
        }
        value.forEach { (key, nested) -> validateNestedRanges(nested, "$path.$key", violations) }
    }

    private fun validateRange(range: NumericRange, path: String, violations: MutableList<ReferenceIntegrityViolation>) {
        if ((range.min == null && range.minInclusive) || (range.max == null && range.maxInclusive) ||
            (range.min != null && range.max != null && (range.min > range.max || (range.min == range.max && !(range.minInclusive && range.maxInclusive))))
        ) {
            violations += violation(ReferenceIntegrityViolationCode.INVALID_RANGE, path, "Range has an invalid boundary")
        }
    }

    private fun duplicateIds(ids: List<String>): Set<String> = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    private fun violation(code: ReferenceIntegrityViolationCode, path: String, message: String) = ReferenceIntegrityViolation(code, path, message)
    private data class DatasetMetadata(val id: String, val activationState: DatasetActivationState, val domain: ReferenceDomain, val purpose: ReferencePurpose, val evidenceIds: List<String>)

    private const val SELF_MONITORING_DATASET_ID = "self_monitoring_glucose"
}

private fun JsonElement?.asNumberOrNull(): Double? = (this as? JsonPrimitive)?.content?.toDoubleOrNull()
private fun JsonElement?.asBooleanOrNull(): Boolean? = (this as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
