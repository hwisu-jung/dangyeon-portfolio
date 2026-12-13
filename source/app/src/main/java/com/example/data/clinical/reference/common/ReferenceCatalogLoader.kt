package com.example.data.clinical.reference.common

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.SerializationException

class ReferenceCatalogLoader(private val readAsset: (String) -> String) {
    constructor(context: Context) : this(AndroidAssetTextReader(context)::readText)

    fun load(): ReferenceCatalog {
        try {
            val document = json.decodeFromString<ReferenceCatalogDocument>(readAsset(CATALOG_ASSET_PATH))
            validateCatalogDescriptors(document)
            val catalog = ReferenceCatalog(
                document = document,
                selfMonitoring = readDataset(document, SELF_MONITORING_DATASET_ID),
                cgm = readDataset(document, CGM_DATASET_ID),
                contextualGuidance = readDataset(document, CONTEXTUAL_GUIDANCE_DATASET_ID)
            )
            ReferenceIntegrityValidator.validate(catalog)
            return catalog
        } catch (error: ReferenceCatalogIntegrityException) {
            throw error
        } catch (error: SerializationException) {
            throw ReferenceCatalogIntegrityException(
                listOf(ReferenceIntegrityViolation(ReferenceIntegrityViolationCode.MALFORMED_REFERENCE, "$", "Reference JSON could not be parsed")),
                error
            )
        }
    }

    private fun datasetPath(document: ReferenceCatalogDocument, datasetId: String): String =
        document.datasets.singleOrNull { it.datasetId == datasetId }?.assetPath
            ?: throw ReferenceCatalogIntegrityException(
                listOf(ReferenceIntegrityViolation(
                    ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE,
                    "$.datasets",
                    "Catalog is missing dataset $datasetId"
                ))
            )

    private inline fun <reified T> readDataset(document: ReferenceCatalogDocument, datasetId: String): T {
        val assetPath = datasetPath(document, datasetId)
        if (assetPath.isBlank()) throw brokenDatasetLinkage(datasetId, assetPath, null)
        val jsonText = try {
            readAsset(assetPath)
        } catch (error: Exception) {
            throw brokenDatasetLinkage(datasetId, assetPath, error)
        }
        return json.decodeFromString(jsonText)
    }

    private fun brokenDatasetLinkage(
        datasetId: String,
        assetPath: String,
        cause: Throwable?
    ) = ReferenceCatalogIntegrityException(
        listOf(ReferenceIntegrityViolation(
            ReferenceIntegrityViolationCode.BROKEN_DATASET_LINKAGE,
            "$.datasets[datasetId=$datasetId].assetPath=$assetPath",
            "Dataset asset cannot be read for $datasetId"
        )),
        cause
    )

    private fun validateCatalogDescriptors(document: ReferenceCatalogDocument) {
        val duplicates = document.datasets.groupingBy { it.datasetId }.eachCount().filterValues { it > 1 }.keys
        if (duplicates.isNotEmpty()) {
            throw ReferenceCatalogIntegrityException(
                duplicates.map { datasetId ->
                    ReferenceIntegrityViolation(
                        ReferenceIntegrityViolationCode.DUPLICATE_DATASET_ID,
                        "$.datasets[datasetId=$datasetId]",
                        "datasetId is duplicated: $datasetId"
                    )
                }
            )
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = false }
        const val CATALOG_ASSET_PATH = "clinical_reference_catalog.json"
        const val SELF_MONITORING_DATASET_ID = "self_monitoring_glucose"
        const val CGM_DATASET_ID = "cgm_time_in_range"
        const val CONTEXTUAL_GUIDANCE_DATASET_ID = "contextual_action_guidance"
    }
}
