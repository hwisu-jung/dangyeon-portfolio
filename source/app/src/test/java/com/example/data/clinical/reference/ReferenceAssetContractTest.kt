package com.example.data.clinical.reference

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.URI

@RunWith(RobolectricTestRunner::class)
class ReferenceAssetContractTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun packagedAssetsSatisfyFullReferenceContract() {
        val catalog = assetJson("clinical_reference_catalog.json")
        assertEquals(2, catalog.getInt("catalogVersion"))
        val catalogDatasets = objects(requireNonEmptyArray(catalog, "datasets", "catalog"))
        val datasetIds = catalogDatasets.map { it.getString("datasetId") }
        assertUnique(datasetIds, "catalog dataset IDs")
        assertEquals(
            mapOf(
                "self_monitoring_glucose" to "ACTIVE_MVP",
                "cgm_time_in_range" to "PRESERVED_FUTURE",
                "contextual_action_guidance" to "PRESERVED_FUTURE"
            ),
            catalogDatasets.associate { it.getString("datasetId") to it.getString("activationState") }
        )
        val sources = requireNonEmptyArray(catalog, "sources", "catalog")
        val sourceIds = objects(sources).map { it.getString("sourceId") }
        assertUnique(sourceIds, "source IDs")
        objects(sources).forEach { source ->
            val url = source.getString("sourceUrl")
            val uri = URI(url)
            assertTrue("source URL must be HTTPS: $url", uri.scheme == "https")
            assertFalse("source URL must have a host: $url", uri.host.isNullOrBlank())
        }

        val assets = mapOf(
            "self_monitoring_glucose" to assetJson("references/self_monitoring_references.json"),
            "cgm_time_in_range" to assetJson("references/cgm_time_in_range_references.json"),
            "contextual_action_guidance" to assetJson("references/contextual_action_guidance.json")
        )
        catalogDatasets.forEach { entry ->
            val datasetId = entry.getString("datasetId")
            val asset = assets.getValue(datasetId)
            assertEquals(datasetId, asset.getString("datasetId"))
            assertEquals(entry.getString("activationState"), asset.getString("activationState"))
            assertEquals(requireEvidenceIds(asset, datasetId).toSet(), requireEvidenceIds(entry, "catalog.$datasetId").toSet())
        }
        validateSelfMonitoring(assets.getValue("self_monitoring_glucose"), sourceIds)
        validateCgm(assets.getValue("cgm_time_in_range"), sourceIds)
        validateGuidance(assets.getValue("contextual_action_guidance"), sourceIds)
    }

    @Test
    fun contractRejectsMissingEmptyAndMalformedStructures() {
        val sourceIds = objects(requireNonEmptyArray(assetJson("clinical_reference_catalog.json"), "sources", "catalog"))
            .map { it.getString("sourceId") }

        val missingRules = assetJson("references/self_monitoring_references.json")
        missingRules.remove("populationVariants")
        assertRejects { validateSelfMonitoring(missingRules, sourceIds) }

        val missingTimingPopulation = assetJson("references/self_monitoring_references.json")
        missingTimingPopulation.getJSONArray("populationVariants").getJSONObject(0)
            .getJSONArray("measurementContextGuidance").getJSONObject(0).remove("population")
        assertRejects { validateSelfMonitoring(missingTimingPopulation, sourceIds) }

        val emptyGuidance = assetJson("references/contextual_action_guidance.json")
        emptyGuidance.put("guidance", JSONArray())
        assertRejects { validateGuidance(emptyGuidance, sourceIds) }

        val missingPopulation = assetJson("references/cgm_time_in_range_references.json")
        missingPopulation.getJSONArray("rules").getJSONObject(0).remove("population")
        assertRejects { validateCgm(missingPopulation, sourceIds) }

        val malformedBoundary = assetJson("references/cgm_time_in_range_references.json")
        malformedBoundary.getJSONArray("rules").getJSONObject(0).getJSONObject("glucoseThreshold").put("minInclusive", "true")
        assertRejects { validateCgm(malformedBoundary, sourceIds) }

        val malformedApprovedFact = assetJson("references/contextual_action_guidance.json")
        malformedApprovedFact.getJSONArray("guidance").getJSONObject(0).getJSONObject("approvedFacts")
            .getJSONObject("oralGlucoseGrams").remove("minInclusive")
        assertRejects { validateGuidance(malformedApprovedFact, sourceIds) }

        val exerciseGap = assetJson("references/contextual_action_guidance.json")
        guidanceById(exerciseGap, "EXERCISE_BELOW_90_CARBOHYDRATE").getJSONObject("glucoseThreshold").put("max", 80)
        assertRejects { validateGuidance(exerciseGap, sourceIds) }

        val exerciseOverlap = assetJson("references/contextual_action_guidance.json")
        guidanceById(exerciseOverlap, "EXERCISE_BELOW_90_CARBOHYDRATE").getJSONObject("glucoseThreshold").put("max", 100)
        assertRejects { validateGuidance(exerciseOverlap, sourceIds) }
    }

    private fun validateSelfMonitoring(dataset: JSONObject, sourceIds: List<String>) {
        requireFields(dataset, "self monitoring dataset", "datasetId", "activationState", "evidenceIds", "measurement", "populationVariants")
        val evidenceIds = requireEvidenceIds(dataset, "self monitoring dataset")
        val variants = objects(requireNonEmptyArray(dataset, "populationVariants", "self monitoring dataset"))
        assertEquals(2, variants.size)
        assertUnique(variants.map { it.getString("variantId") }, "self-monitoring variant IDs")
        val allRules = mutableListOf<JSONObject>()
        variants.forEach { variant ->
            val variantId = variant.getString("variantId")
            requireFields(variant, "self-monitoring variant", "variantId", "population", "evidenceIds", "individualizationNotice", "measurementContextGuidance", "ruleBindings", "rules")
            val population = variant.getJSONObject("population")
            validatePopulation(population, variantId, false)
            assertTrue(population.getString("diagnosis") in setOf("TYPE_1_DIABETES", "TYPE_2_DIABETES"))
            assertReferencesKnownEvidence(variant.getJSONArray("evidenceIds"), evidenceIds)
            objects(requireNonEmptyArray(variant, "measurementContextGuidance", variantId)).forEach { guidance ->
                requireFields(guidance, "measurement guidance", "guidanceType", "population", "evidenceIds", "evidenceSummary")
                assertEquals(population.toString(), guidance.getJSONObject("population").toString())
                assertEquals("MEASUREMENT_TIME_GUIDANCE_ONLY", guidance.getString("guidanceType"))
                assertReferencesKnownEvidence(guidance.getJSONArray("evidenceIds"), evidenceIds)
            }
            val bindings = variant.getJSONObject("ruleBindings")
            requireFields(bindings, "self-monitoring rule bindings", "premealTargetRuleId", "postmeal2hPreferredTargetRuleId", "hypoglycemiaLevel2RuleId", "hypoglycemiaLevel1RuleId")
            assertTrue(bindings.has("fastingTargetRuleId"))
            assertTrue(bindings.has("postmeal2hAcceptableTargetRuleId"))
            val rules = objects(requireNonEmptyArray(variant, "rules", variantId))
            assertUnique(rules.map { it.getString("ruleId") }, "$variantId rule IDs")
            allRules += rules
            rules.forEach { rule ->
                requireFields(rule, "self-monitoring rule", "ruleId", "ruleType", "population", "measurementContext", "threshold", "sourceIds", "evidenceIds", "sourceLocation")
                assertEquals(population.toString(), rule.getJSONObject("population").toString())
                assertValidBoundary(rule.getJSONObject("threshold"), rule.getString("ruleId"))
                assertReferencesKnownSources(rule.getJSONArray("sourceIds"), sourceIds)
                assertReferencesKnownEvidence(rule.getJSONArray("evidenceIds"), evidenceIds)
                if (population.getString("diagnosis") == "TYPE_2_DIABETES" && rule.getString("ruleType") == "TARGET_COMPARISON") {
                    assertEquals(41, rule.getJSONObject("sourceLocation").getInt("pdfPage"))
                    if (rule.getString("measurementContext") == "POSTMEAL_2H") {
                        assertEquals(35, rule.getJSONObject("conditionSourceLocation").getInt("pdfPage"))
                    }
                    requireFields(
                        rule,
                        "type 2 target rule",
                        "sourceValueProvenance"
                    )
                    val provenance = rule.getJSONObject("sourceValueProvenance")
                    requireFields(
                        provenance,
                        "source-value provenance",
                        "sourceUnit",
                        "sourceMin",
                        "sourceMax",
                        "canonicalUnit",
                        "canonicalizationMethod",
                        "precisionNote"
                    )
                    assertEquals("mmol/L", provenance.getString("sourceUnit"))
                    assertEquals("mg/dL", provenance.getString("canonicalUnit"))
                    assertEquals("SOURCE_PUBLISHED_EQUIVALENT", provenance.getString("canonicalizationMethod"))
                    assertTrue(provenance.getDouble("sourceMin") < provenance.getDouble("sourceMax"))
                    assertTrue(provenance.getString("precisionNote").isNotBlank())
                }
            }
            val bindingIds = listOf(
                if (bindings.isNull("fastingTargetRuleId")) "" else bindings.getString("fastingTargetRuleId"),
                bindings.getString("premealTargetRuleId"),
                bindings.getString("postmeal2hPreferredTargetRuleId"),
                if (bindings.isNull("postmeal2hAcceptableTargetRuleId")) "" else bindings.getString("postmeal2hAcceptableTargetRuleId"),
                bindings.getString("hypoglycemiaLevel2RuleId"),
                bindings.getString("hypoglycemiaLevel1RuleId")
            ).filter { it.isNotBlank() }
            bindingIds.forEach { id -> assertTrue("$variantId binding must resolve: $id", rules.any { it.getString("ruleId") == id }) }
            if (population.getString("diagnosis") == "TYPE_1_DIABETES") {
                assertTrue(bindings.isNull("fastingTargetRuleId"))
                assertTrue(bindings.isNull("postmeal2hAcceptableTargetRuleId"))
            } else {
                assertFalse(bindings.isNull("fastingTargetRuleId"))
                assertFalse(bindings.isNull("postmeal2hAcceptableTargetRuleId"))
            }
        }
        assertUnique(allRules.map { it.getString("ruleId") }, "global self-monitoring rule IDs")
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_PREMEAL_GENERAL_TARGET" }.getJSONObject("threshold"), 80.0, true, 130.0, true)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_POSTMEAL_2H_GENERAL_TARGET" }.getJSONObject("threshold"), null, false, 180.0, false)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_T2_FASTING_GENERAL_TARGET" }.getJSONObject("threshold"), 70.0, true, 144.0, true)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET" }.getJSONObject("threshold"), 70.0, true, 144.0, true)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET" }.getJSONObject("threshold"), 70.0, true, 160.0, true)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_HYPOGLYCEMIA_LEVEL_2" }.getJSONObject("threshold"), null, false, 54.0, false)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_HYPOGLYCEMIA_LEVEL_1" }.getJSONObject("threshold"), 54.0, true, 70.0, false)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_T2_HYPOGLYCEMIA_LEVEL_2" }.getJSONObject("threshold"), null, false, 54.0, false)
        assertBoundary(allRules.single { it.getString("ruleId") == "SMBG_T2_HYPOGLYCEMIA_LEVEL_1" }.getJSONObject("threshold"), 54.0, true, 70.0, false)
    }

    private fun validateCgm(dataset: JSONObject, sourceIds: List<String>) {
        requireFields(dataset, "CGM dataset", "datasetId", "activationState", "population", "evidenceIds", "rules")
        validatePopulation(dataset.getJSONObject("population"), "CGM dataset", true)
        val evidenceIds = requireEvidenceIds(dataset, "CGM dataset")
        val rules = objects(requireNonEmptyArray(dataset, "rules", "CGM dataset"))
        assertUnique(rules.map { it.getString("ruleId") }, "CGM rule IDs")
        val allowedMetrics = setOf("TIME_ABOVE_RANGE_LEVEL_2_PERCENT", "TIME_ABOVE_RANGE_LEVEL_1_PERCENT", "TIME_IN_RANGE_PERCENT", "TIME_BELOW_RANGE_LEVEL_1_PERCENT", "TIME_BELOW_RANGE_LEVEL_2_PERCENT")
        rules.forEach { rule ->
            requireFields(rule, "CGM rule", "ruleId", "metric", "population", "glucoseThreshold", "targetPercent", "sourceIds", "evidenceIds", "sourceLocation")
            assertTrue("unsupported CGM metric", rule.getString("metric") in allowedMetrics)
            validatePopulation(rule.getJSONObject("population"), rule.getString("ruleId"), true)
            assertValidBoundary(rule.getJSONObject("glucoseThreshold"), rule.getString("ruleId"))
            val target = rule.getJSONObject("targetPercent")
            requireFields(target, "CGM target", "operator", "value")
            assertTrue("unsupported target operator", target.getString("operator") in setOf("LESS_THAN", "GREATER_THAN"))
            assertReferencesKnownSources(rule.getJSONArray("sourceIds"), sourceIds)
            assertReferencesKnownEvidence(rule.getJSONArray("evidenceIds"), evidenceIds)
        }
        val coverage = setOf("TIME_ABOVE_RANGE_LEVEL_2_PERCENT", "TIME_ABOVE_RANGE_LEVEL_1_PERCENT", "TIME_IN_RANGE_PERCENT", "TIME_BELOW_RANGE_LEVEL_1_PERCENT")
        listOf("GENERAL", "HIGH_RISK_OR_OLDER_ADULT").forEach { riskGroup ->
            val metrics = rules.filter { it.getJSONObject("population").getString("riskGroup") == riskGroup }.map { it.getString("metric") }.toSet()
            assertTrue("$riskGroup CGM targets are incomplete", metrics.containsAll(coverage))
        }
    }

    private fun validateGuidance(dataset: JSONObject, sourceIds: List<String>) {
        requireFields(dataset, "contextual guidance dataset", "datasetId", "activationState", "population", "evidenceIds", "guidance")
        validatePopulation(dataset.getJSONObject("population"), "contextual guidance dataset", true)
        val evidenceIds = requireEvidenceIds(dataset, "contextual guidance dataset")
        val items = objects(requireNonEmptyArray(dataset, "guidance", "contextual guidance dataset"))
        assertUnique(items.map { it.getString("guidanceId") }, "guidance IDs")
        items.forEach { item ->
            requireFields(item, "guidance item", "guidanceId", "guidanceType", "population", "requiredInputs", "conditions", "approvedFacts", "sourceIds", "evidenceIds", "sourceLocation")
            assertTrue("unsupported guidance type", item.getString("guidanceType") in setOf("HYPOGLYCEMIA_MANAGEMENT", "PRE_EXERCISE"))
            validatePopulation(item.getJSONObject("population"), item.getString("guidanceId"), true)
            requireNonEmptyArray(item, "requiredInputs", item.getString("guidanceId"))
            assertTrue("${item.getString("guidanceId")} conditions cannot be empty", item.getJSONObject("conditions").length() > 0)
            assertTrue("${item.getString("guidanceId")} approved facts cannot be empty", item.getJSONObject("approvedFacts").length() > 0)
            item.optJSONObject("glucoseThreshold")?.let { assertValidBoundary(it, item.getString("guidanceId")) }
            assertApprovedFactRanges(item.getJSONObject("approvedFacts"), item.getString("guidanceId"))
            assertReferencesKnownSources(item.getJSONArray("sourceIds"), sourceIds)
            assertReferencesKnownEvidence(item.getJSONArray("evidenceIds"), evidenceIds)
        }
        val byId = items.associateBy { it.getString("guidanceId") }
        val below = byId.getValue("EXERCISE_BELOW_90_CARBOHYDRATE")
        val mid = byId.getValue("EXERCISE_90_TO_150_CARBOHYDRATE")
        val upper = byId.getValue("EXERCISE_150_TO_250_DELAY_CARBOHYDRATE")
        val ketone250 = byId.getValue("EXERCISE_250_TO_350_STOP_FOR_KETONES")
        val noKetone250 = byId.getValue("EXERCISE_250_TO_350_NO_KETONES")
        val ketone350 = byId.getValue("EXERCISE_AT_LEAST_350_STOP_FOR_KETONES")
        val noKetone350 = byId.getValue("EXERCISE_AT_LEAST_350_NO_KETONES")
        assertBoundary(below.getJSONObject("glucoseThreshold"), null, false, 90.0, false)
        assertBoundary(mid.getJSONObject("glucoseThreshold"), 90.0, true, 150.0, false)
        assertBoundary(upper.getJSONObject("glucoseThreshold"), 150.0, true, 250.0, false)
        assertBoundary(ketone250.getJSONObject("glucoseThreshold"), 250.0, true, 350.0, false)
        assertBoundary(noKetone250.getJSONObject("glucoseThreshold"), 250.0, true, 350.0, false)
        assertBoundary(ketone350.getJSONObject("glucoseThreshold"), 350.0, true, null, false)
        assertBoundary(noKetone350.getJSONObject("glucoseThreshold"), 350.0, true, null, false)
        assertTrue(mid.getString("boundaryInterpretation").contains("구현 해석"))
        assertTrue(upper.getString("boundaryInterpretation").contains("구현 해석"))
        assertEquals(listOf("KETONE_STATUS"), strings(ketone250.getJSONArray("requiredInputs")))
        assertEquals(listOf("KETONE_STATUS"), strings(ketone350.getJSONArray("requiredInputs")))
        assertEquals("MODERATE_OR_LARGE", ketone250.getJSONObject("conditions").getString("ketoneStatus"))
        assertEquals("MODERATE_OR_LARGE", ketone350.getJSONObject("conditions").getString("ketoneStatus"))
        assertEquals("NONE_OR_TRACE", noKetone250.getJSONObject("conditions").getString("ketoneStatus"))
        assertEquals("NONE_OR_TRACE", noKetone350.getJSONObject("conditions").getString("ketoneStatus"))
        assertExercisePartition("moderate-or-large ketone", listOf(below, mid, upper, ketone250, ketone350))
        assertExercisePartition("none-or-trace ketone", listOf(below, mid, upper, noKetone250, noKetone350))
    }

    private fun validatePopulation(population: JSONObject, path: String, riskRequired: Boolean) {
        val fields = if (riskRequired) arrayOf("ageGroup", "diagnosis", "pregnancyStatus", "riskGroup") else arrayOf("ageGroup", "diagnosis", "pregnancyStatus")
        requireFields(population, "$path population", *fields)
        assertTrue("$path has unsupported age group", population.getString("ageGroup") in setOf("ADULT", "AGE_UNSPECIFIED"))
        assertTrue("$path has unsupported diagnosis", population.getString("diagnosis") in setOf("TYPE_1_DIABETES", "TYPE_2_DIABETES", "TYPE_1_OR_TYPE_2_DIABETES", "DIAGNOSED_DIABETES"))
        assertTrue("$path has unsupported pregnancy status", population.getString("pregnancyStatus") in setOf("NOT_PREGNANT", "PREGNANCY_STATUS_UNSPECIFIED"))
        if (riskRequired) assertTrue("$path has unsupported risk group", population.getString("riskGroup") in setOf("GENERAL", "MIXED_BY_RULE", "MIXED_BY_GUIDANCE", "HIGH_RISK_OR_OLDER_ADULT", "HIGH_HYPOGLYCEMIA_RISK"))
    }

    private fun assertApprovedFactRanges(value: Any, path: String) {
        if (value !is JSONObject) return
        if (value.has("min") || value.has("max")) assertValidBoundary(value, "$path approved fact range")
        value.keys().forEach { key -> assertApprovedFactRanges(value.get(key), "$path.$key") }
    }

    private fun assertValidBoundary(boundary: JSONObject, path: String) {
        listOf("min", "minInclusive", "max", "maxInclusive").forEach {
            require(boundary.has(it)) { "$path is missing $it" }
        }
        require(boundary.get("minInclusive") is Boolean) { "$path minInclusive must be Boolean" }
        require(boundary.get("maxInclusive") is Boolean) { "$path maxInclusive must be Boolean" }
        val min = numberOrNull(boundary, "min", path)
        val max = numberOrNull(boundary, "max", path)
        if (min != null && max != null) require(min <= max) { "$path has inverted range" }
    }

    private fun assertBoundary(boundary: JSONObject, min: Double?, minInclusive: Boolean, max: Double?, maxInclusive: Boolean) {
        assertEquals(min, numberOrNull(boundary, "min", "boundary"))
        assertEquals(minInclusive, boundary.getBoolean("minInclusive"))
        assertEquals(max, numberOrNull(boundary, "max", "boundary"))
        assertEquals(maxInclusive, boundary.getBoolean("maxInclusive"))
    }

    private fun assertExercisePartition(path: String, branches: List<JSONObject>) {
        branches.zipWithNext().forEach { (left, right) ->
            val leftBoundary = left.getJSONObject("glucoseThreshold")
            val rightBoundary = right.getJSONObject("glucoseThreshold")
            assertEquals(
                "$path exercise partition has a gap or numeric mismatch between ${left.getString("guidanceId")} and ${right.getString("guidanceId")}",
                numberOrNull(leftBoundary, "max", path),
                numberOrNull(rightBoundary, "min", path)
            )
            assertTrue(
                "$path exercise partition must assign each shared boundary exactly once",
                leftBoundary.getBoolean("maxInclusive") != rightBoundary.getBoolean("minInclusive")
            )
        }
    }

    private fun numberOrNull(value: JSONObject, field: String, path: String): Double? {
        if (value.isNull(field)) return null
        val number = value.get(field)
        require(number is Number) { "$path.$field must be numeric or null" }
        return number.toDouble()
    }

    private fun requireEvidenceIds(value: JSONObject, path: String): List<String> {
        val ids = strings(requireNonEmptyArray(value, "evidenceIds", path))
        assertUnique(ids, "$path evidence IDs")
        ids.forEach { assertTrue("$path evidence ID is malformed", it.matches(Regex("(KDA|IDF)2025-[A-Z0-9-]+"))) }
        return ids
    }

    private fun assertReferencesKnownSources(references: JSONArray, sourceIds: List<String>) {
        strings(references).also { ids -> assertTrue("sourceIds must not be empty", ids.isNotEmpty()); ids.forEach { assertTrue("unknown source ID $it", it in sourceIds) } }
    }

    private fun assertReferencesKnownEvidence(references: JSONArray, evidenceIds: List<String>) {
        strings(references).also { ids -> assertTrue("evidenceIds must not be empty", ids.isNotEmpty()); ids.forEach { assertTrue("unknown evidence ID $it", it in evidenceIds) } }
    }

    private fun requireFields(value: JSONObject, path: String, vararg fields: String) {
        fields.forEach { require(value.has(it) && !value.isNull(it)) { "$path is missing $it" } }
    }

    private fun requireNonEmptyArray(value: JSONObject, field: String, path: String): JSONArray {
        require(value.has(field) && !value.isNull(field)) { "$path is missing $field" }
        val array = value.get(field)
        require(array is JSONArray && array.length() > 0) { "$path.$field must be a non-empty array" }
        return array
    }

    private fun objects(array: JSONArray): List<JSONObject> = (0 until array.length()).map { array.getJSONObject(it) }
    private fun strings(array: JSONArray): List<String> = (0 until array.length()).map { array.getString(it) }
    private fun guidanceById(dataset: JSONObject, id: String): JSONObject =
        objects(dataset.getJSONArray("guidance")).single { it.getString("guidanceId") == id }
    private fun assertUnique(ids: List<String>, label: String) = assertEquals("$label must be unique", ids.size, ids.toSet().size)
    private fun assertRejects(block: () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        } catch (_: AssertionError) {
            rejected = true
        }
        assertTrue("malformed contract input must be rejected", rejected)
    }
    private fun assetJson(path: String): JSONObject = context.assets.open(path).bufferedReader().use { JSONObject(it.readText()) }
}
