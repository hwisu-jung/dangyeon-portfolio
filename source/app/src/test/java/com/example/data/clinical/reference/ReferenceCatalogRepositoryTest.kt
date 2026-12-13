package com.example.data.clinical.reference

import com.example.data.clinical.reference.cgm.CgmReferenceRepository
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.AndroidAssetTextReader
import com.example.data.clinical.reference.common.ReferenceCatalogIntegrityException
import com.example.data.clinical.reference.common.ReferenceIntegrityViolationCode
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.common.MvpReferenceRepositoryProvider
import com.example.data.clinical.reference.common.InactiveDatasetAccessException
import com.example.data.clinical.reference.common.SourceRepository
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.json.JSONArray
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
class ReferenceCatalogRepositoryTest {
    @Test
    fun androidAssetLoaderReadsThePackagedCatalog() {
        val context: Context = ApplicationProvider.getApplicationContext()

        assertEquals("kda-2025-clinical-reference-catalog", ReferenceCatalogLoader(context).load().document.catalogId)
    }

    @Test
    fun commonAndroidAssetReaderReturnsPackagedReferenceText() {
        val context: Context = ApplicationProvider.getApplicationContext()

        assertTrue(AndroidAssetTextReader(context).readText("clinical_reference_catalog.json").contains("kda-2025-clinical-reference-catalog"))
    }

    @Test
    fun repositoriesReturnOnlyExactKeysFromTheirOwnDomains() {
        val catalog = loadValidCatalog()

        val selfMonitoring = SelfMonitoringReferenceRepository(catalog)
        val cgm = CgmReferenceRepository(catalog)
        val guidance = ContextualGuidanceRepository(catalog)
        val sources = SourceRepository(catalog)

        assertEquals(
            "SMBG_PREMEAL_GENERAL_TARGET",
            (selfMonitoring.findRule("SMBG_PREMEAL_GENERAL_TARGET") as ReferenceLookupResult.Found).value.ruleId
        )
        assertEquals(
            "CGM_TIR_GENERAL_ADULT",
            (cgm.findRule("CGM_TIR_GENERAL_ADULT") as ReferenceLookupResult.Found).value.ruleId
        )
        assertEquals(
            "HYPO_AWAKE_ORAL_GLUCOSE",
            (guidance.findGuidance("HYPO_AWAKE_ORAL_GLUCOSE") as ReferenceLookupResult.Found).value.guidanceId
        )
        assertEquals(
            "KDA2025-FULL-V9",
            (sources.findSource("KDA2025-FULL-V9") as ReferenceLookupResult.Found).value.sourceId
        )

        assertTrue(selfMonitoring.findRule("smbg_premeal_general_target") is ReferenceLookupResult.NotFound)
        assertTrue(selfMonitoring.findRule("CGM_TIR_GENERAL_ADULT") is ReferenceLookupResult.DomainFailure)
        assertTrue(cgm.findRule("SMBG_PREMEAL_GENERAL_TARGET") is ReferenceLookupResult.DomainFailure)
        assertTrue(guidance.findGuidance("HYPO_AWAKE_ORAL_GLUCOSE ") is ReferenceLookupResult.NotFound)
    }

    @Test
    fun loaderRejectsDuplicateRuleIdentifiers() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.DUPLICATE_RULE_ID) {
            loadCatalogWith("references/self_monitoring_references.json") { text ->
                text.replace("\"ruleId\": \"SMBG_POSTMEAL_2H_GENERAL_TARGET\"", "\"ruleId\": \"SMBG_PREMEAL_GENERAL_TARGET\"")
            }
        }
    }

    @Test
    fun loaderRejectsDuplicateDatasetIdentifiersWithAnIntegrityFailure() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.DUPLICATE_DATASET_ID) {
            loadCatalogWith("clinical_reference_catalog.json") { text ->
                text.replace("\"datasetId\": \"cgm_time_in_range\"", "\"datasetId\": \"self_monitoring_glucose\"")
            }
        }
    }

    @Test
    fun loaderRejectsRulesLinkedToUnknownSources() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_SOURCE_REFERENCE) {
            loadCatalogWith("references/self_monitoring_references.json") { text ->
                text.replace("\"sourceIds\": [\"KDA2025-FULL-V9\"]", "\"sourceIds\": [\"UNKNOWN-SOURCE\"]")
            }
        }
    }

    @Test
    fun loaderRejectsRulesLinkedToUnknownEvidence() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(0)
                        .put("evidenceIds", JSONArray().put("UNKNOWN-EVIDENCE"))
                })
            )
        }
    }

    @Test
    fun loaderRejectsEvidenceBorrowedFromAnotherDataset() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(0)
                        .put("evidenceIds", JSONArray().put("KDA2025-3-1-CGM-TIR"))
                })
            )
        }
    }

    @Test
    fun loaderRejectsEmptyNumericRanges() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.INVALID_RANGE) {
            loadCatalogWith("references/self_monitoring_references.json") { text ->
                text.replace("\"min\": 80, \"minInclusive\": true, \"max\": 130", "\"min\": 131, \"minInclusive\": true, \"max\": 130")
            }
        }
    }

    @Test
    fun loaderRejectsUnsupportedContractEnums() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWith("clinical_reference_catalog.json") { text ->
                text.replace("\"domain\": \"SELF_MONITORING_CAPILLARY_GLUCOSE\"", "\"domain\": \"UNSUPPORTED_DOMAIN\"")
            }
        }
    }

    @Test
    fun loaderRejectsCgmPopulationWithoutRiskGroup() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWith("references/cgm_time_in_range_references.json") { text ->
                text.replace(
                    "\"pregnancyStatus\": \"NOT_PREGNANT\", \"riskGroup\": \"MIXED_BY_RULE\"",
                    "\"pregnancyStatus\": \"NOT_PREGNANT\""
                )
            }
        }
    }

    @Test
    fun mvpProviderRegistersOnlyTheActiveSelfMonitoringDataset() {
        val provider = MvpReferenceRepositoryProvider(loadValidCatalog())

        assertEquals(
            "SMBG_HYPOGLYCEMIA_LEVEL_1",
            (provider.selfMonitoringRepository().findRule("SMBG_HYPOGLYCEMIA_LEVEL_1") as ReferenceLookupResult.Found).value.ruleId
        )
        val error = assertThrows(InactiveDatasetAccessException::class.java) {
            provider.requireActiveDataset("cgm_time_in_range")
        }
        assertEquals("INACTIVE_DATASET_ACCESS", error.reasonCode)
        assertEquals("cgm_time_in_range", error.datasetId)
    }

    @Test
    fun loaderRejectsCgmActivationEvenWhenDescriptorAndDatasetAreBothMutatedActive() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE) {
            loadCatalogWithJsonMutations(
                mapOf(
                    "clinical_reference_catalog.json" to { catalog ->
                        catalog.datasetDescriptor("cgm_time_in_range").put("activationState", "ACTIVE_MVP")
                    },
                    "references/cgm_time_in_range_references.json" to { dataset ->
                        dataset.put("activationState", "ACTIVE_MVP")
                    }
                )
            )
        }
    }

    @Test
    fun loaderRejectsAnExtraActiveDatasetDescriptor() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE) {
            loadCatalogWithJsonMutations(
                mapOf("clinical_reference_catalog.json" to { catalog ->
                    catalog.datasetDescriptor("cgm_time_in_range").put("activationState", "ACTIVE_MVP")
                })
            )
        }
    }

    @Test
    fun loaderRejectsGuidanceActivationEvenWhenDescriptorAndDatasetAreBothMutatedActive() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE) {
            loadCatalogWithJsonMutations(
                mapOf(
                    "clinical_reference_catalog.json" to { catalog ->
                        catalog.datasetDescriptor("contextual_action_guidance").put("activationState", "ACTIVE_MVP")
                    },
                    "references/contextual_action_guidance.json" to { dataset ->
                        dataset.put("activationState", "ACTIVE_MVP")
                    }
                )
            )
        }
    }

    @Test
    fun providerRejectsCgmEvenIfAnInMemoryCatalogClaimsItIsActive() {
        val catalog = loadValidCatalog()
        val mutated = catalog.copy(
            document = catalog.document.copy(
                datasets = catalog.document.datasets.map {
                    if (it.datasetId == "cgm_time_in_range") it.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP) else it
                }
            ),
            cgm = catalog.cgm.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP)
        )

        val error = assertThrows(InactiveDatasetAccessException::class.java) {
            MvpReferenceRepositoryProvider(mutated).requireActiveDataset("cgm_time_in_range")
        }

        assertEquals("INACTIVE_DATASET_ACCESS", error.reasonCode)
    }

    @Test
    fun providerRejectsGuidanceEvenIfAnInMemoryCatalogClaimsItIsActive() {
        val catalog = loadValidCatalog()
        val mutated = catalog.copy(
            document = catalog.document.copy(
                datasets = catalog.document.datasets.map {
                    if (it.datasetId == "contextual_action_guidance") it.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP) else it
                }
            ),
            contextualGuidance = catalog.contextualGuidance.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP)
        )

        assertThrows(InactiveDatasetAccessException::class.java) {
            MvpReferenceRepositoryProvider(mutated).requireActiveDataset("contextual_action_guidance")
        }
    }

    @Test
    fun providerRejectsSelfMonitoringAccessWhenAnotherInMemoryDatasetClaimsActive() {
        val catalog = loadValidCatalog()
        val mutated = catalog.copy(
            document = catalog.document.copy(
                datasets = catalog.document.datasets.map {
                    if (it.datasetId == "cgm_time_in_range") it.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP) else it
                }
            ),
            cgm = catalog.cgm.copy(activationState = com.example.data.clinical.reference.common.DatasetActivationState.ACTIVE_MVP)
        )

        assertThrows(InactiveDatasetAccessException::class.java) {
            MvpReferenceRepositoryProvider(mutated).selfMonitoringRepository()
        }
    }

    @Test
    fun loaderWrapsBlankDatasetAssetPathAsLinkageFailureWithDatasetContext() {
        val error = assertThrows(ReferenceCatalogIntegrityException::class.java) {
            loadCatalogWithJsonMutations(
                mapOf("clinical_reference_catalog.json" to { catalog ->
                    catalog.datasetDescriptor("cgm_time_in_range").put("assetPath", "")
                })
            )
        }

        assertTrue(error.violations.any {
            it.code == ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE && it.path.contains("cgm_time_in_range")
        })
    }

    @Test
    fun loaderWrapsMissingDatasetAssetPathAsLinkageFailureWithDatasetContext() {
        val error = assertThrows(ReferenceCatalogIntegrityException::class.java) {
            loadCatalogWithJsonMutations(
                mapOf("clinical_reference_catalog.json" to { catalog ->
                    catalog.datasetDescriptor("cgm_time_in_range").put("assetPath", "references/missing.json")
                })
            )
        }

        assertTrue(error.violations.any {
            it.code == ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE && it.path.contains("references/missing.json")
        })
    }

    @Test
    fun loaderWrapsUnreadableDatasetAssetAsLinkageFailureWithAssetPath() {
        val error = assertThrows(ReferenceCatalogIntegrityException::class.java) {
            ReferenceCatalogLoader { path ->
                if (path == "references/cgm_time_in_range_references.json") error("simulated unreadable asset")
                packagedAsset(path)
            }.load()
        }

        assertTrue(error.violations.any {
            it.code == ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE && it.path.contains("references/cgm_time_in_range_references.json")
        })
    }

    @Test
    fun loaderRejectsEmptySelfMonitoringPopulationVariants() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset -> dataset.put("populationVariants", JSONArray()) })
            )
        }
    }

    @Test
    fun loaderRejectsEmptyGuidanceCollection() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/contextual_action_guidance.json" to { dataset -> dataset.put("guidance", JSONArray()) })
            )
        }
    }

    @Test
    fun loaderRejectsEmptyCgmRules() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/cgm_time_in_range_references.json" to { dataset -> dataset.put("rules", JSONArray()) })
            )
        }
    }

    @Test
    fun loaderRejectsEmptyCatalogAndDatasetEvidenceIds() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf(
                    "clinical_reference_catalog.json" to { catalog ->
                        catalog.datasetDescriptor("self_monitoring_glucose").put("evidenceIds", JSONArray())
                    },
                    "references/self_monitoring_references.json" to { dataset -> dataset.put("evidenceIds", JSONArray()) }
                )
            )
        }
    }

    @Test
    fun loaderRejectsRuleWithoutEvidenceIds() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(0)
                        .getJSONArray("rules").getJSONObject(0).put("evidenceIds", JSONArray())
                })
            )
        }
    }

    @Test
    fun loaderRejectsDuplicateSelfMonitoringPopulationVariants() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    val variants = dataset.getJSONArray("populationVariants")
                    variants.getJSONObject(1).put("variantId", variants.getJSONObject(0).getString("variantId"))
                })
            )
        }
    }

    @Test
    fun loaderRejectsBindingsThatResolveOutsideTheirPopulationVariant() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONObject("ruleBindings").put("premealTargetRuleId", "SMBG_PREMEAL_GENERAL_TARGET")
                })
            )
        }
    }

    @Test
    fun loaderRejectsRulesWhosePopulationDiffersFromTheirVariant() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(0)
                        .getJSONObject("population").put("diagnosis", "TYPE_1_DIABETES")
                })
            )
        }
    }

    @Test
    fun loaderRejectsNonPositiveRuleSourceLocations() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.BROKEN_SOURCE_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(0)
                        .getJSONObject("sourceLocation").put("pdfPage", 0)
                })
            )
        }
    }

    @Test
    fun loaderRejectsTamperedType2SourceValueProvenance() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(0)
                        .getJSONObject("sourceValueProvenance").put("canonicalUnit", "mmol/L")
                })
            )
        }
    }

    @Test
    fun loaderRejectsType2PostmealRulesWithoutMealStartTiming() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(2).remove("timingAnchor")
                })
            )
        }
    }

    @Test
    fun loaderRejectsSafetyThresholdGapsAndPostmealTargetInversions() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.INVALID_RANGE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(5)
                        .getJSONObject("threshold").put("min", 55)
                })
            )
        }
        assertIntegrityViolation(ReferenceIntegrityViolationCode.INVALID_RANGE) {
            loadCatalogWithJsonMutations(
                mapOf("references/self_monitoring_references.json" to { dataset ->
                    dataset.getJSONArray("populationVariants").getJSONObject(1)
                        .getJSONArray("rules").getJSONObject(3)
                        .getJSONObject("threshold").put("max", 140)
                })
            )
        }
    }

    @Test
    fun loaderRejectsGuidanceWithoutRequiredInputs() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/contextual_action_guidance.json" to { dataset ->
                    dataset.getJSONArray("guidance").getJSONObject(0).put("requiredInputs", JSONArray())
                })
            )
        }
    }

    @Test
    fun loaderRejectsGuidanceWithoutConditions() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/contextual_action_guidance.json" to { dataset ->
                    dataset.getJSONArray("guidance").getJSONObject(0)
                        .put("conditions", JSONObject())
                })
            )
        }
    }

    @Test
    fun loaderRejectsGuidanceWithoutApprovedFacts() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE) {
            loadCatalogWithJsonMutations(
                mapOf("references/contextual_action_guidance.json" to { dataset ->
                    dataset.getJSONArray("guidance").getJSONObject(0).put("approvedFacts", JSONObject())
                })
            )
        }
    }

    @Test
    fun loaderRejectsDuplicateGuidanceIdentifiers() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.DUPLICATE_GUIDANCE_ID) {
            loadCatalogWith("references/contextual_action_guidance.json") { text ->
                text.replace("\"guidanceId\": \"HYPO_RECURRENCE_FOLLOW_UP\"", "\"guidanceId\": \"HYPO_AWAKE_ORAL_GLUCOSE\"")
            }
        }
    }

    @Test
    fun loaderRejectsDuplicateSourceIdentifiers() {
        assertIntegrityViolation(ReferenceIntegrityViolationCode.DUPLICATE_SOURCE_ID) {
            loadCatalogWithJsonMutations(
                mapOf("clinical_reference_catalog.json" to { catalog ->
                    catalog.getJSONArray("sources").put(catalog.getJSONArray("sources").getJSONObject(0))
                })
            )
        }
    }

    private fun loadValidCatalog(): com.example.data.clinical.reference.common.ReferenceCatalog {
        val context: Context = ApplicationProvider.getApplicationContext()
        return ReferenceCatalogLoader { path ->
            context.assets.open(path).bufferedReader().use { it.readText() }
        }.load()
    }

    private fun loadCatalogWith(pathToMutate: String, mutate: (String) -> String) =
        ReferenceCatalogLoader { path ->
            val context: Context = ApplicationProvider.getApplicationContext()
            val original = context.assets.open(path).bufferedReader().use { it.readText() }
            if (path == pathToMutate) mutate(original) else original
        }.load()

    private fun loadCatalogWithJsonMutations(mutations: Map<String, (JSONObject) -> Unit>) =
        ReferenceCatalogLoader { path ->
            val original = packagedAsset(path)
            mutations[path]?.let { mutation -> JSONObject(original).also(mutation).toString() } ?: original
        }.load()

    private fun packagedAsset(path: String): String {
        val context: Context = ApplicationProvider.getApplicationContext()
        return context.assets.open(path).bufferedReader().use { it.readText() }
    }

    private fun JSONObject.datasetDescriptor(datasetId: String): JSONObject =
        getJSONArray("datasets").let { datasets ->
            (0 until datasets.length()).map(datasets::getJSONObject).single { it.getString("datasetId") == datasetId }
        }

    private fun assertIntegrityViolation(
        expected: ReferenceIntegrityViolationCode,
        block: () -> Unit
    ) {
        val error = assertThrows(ReferenceCatalogIntegrityException::class.java) { block() }
        assertTrue(error.violations.any { it.code == expected })
    }
}
