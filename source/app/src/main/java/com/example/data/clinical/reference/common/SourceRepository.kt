package com.example.data.clinical.reference.common

import com.example.data.clinical.reference.selfmonitoring.SelfMonitoringReferenceRepository

class SourceRepository(catalog: ReferenceCatalog) {
    private val sourcesById = catalog.document.sources.associateBy { it.sourceId }

    fun findSource(sourceId: String): ReferenceLookupResult<ReferenceSource> =
        sourcesById[sourceId]?.let { ReferenceLookupResult.Found(it) } ?: ReferenceLookupResult.NotFound(sourceId)
}

class MvpReferenceRepositoryProvider(private val catalog: ReferenceCatalog) {
    private val datasetsById = catalog.document.datasets.associateBy { it.datasetId }

    fun selfMonitoringRepository(): SelfMonitoringReferenceRepository {
        requireActiveDataset("self_monitoring_glucose")
        return SelfMonitoringReferenceRepository(catalog)
    }

    fun requireActiveDataset(datasetId: String): ReferenceDatasetDescriptor {
        val descriptor = datasetsById[datasetId] ?: throw IllegalArgumentException("Unknown dataset: $datasetId")
        if (datasetId != SELF_MONITORING_DATASET_ID || !hasOnlySelfMonitoringActive() || descriptor.activationState != DatasetActivationState.ACTIVE_MVP) {
            throw InactiveDatasetAccessException(datasetId)
        }
        return descriptor
    }

    private fun hasOnlySelfMonitoringActive(): Boolean =
        datasetsById.values.filter { it.activationState == DatasetActivationState.ACTIVE_MVP }.map { it.datasetId }.toSet() == setOf(SELF_MONITORING_DATASET_ID) &&
            catalog.selfMonitoring.activationState == DatasetActivationState.ACTIVE_MVP &&
            catalog.cgm.activationState != DatasetActivationState.ACTIVE_MVP &&
            catalog.contextualGuidance.activationState != DatasetActivationState.ACTIVE_MVP
}

private const val SELF_MONITORING_DATASET_ID = "self_monitoring_glucose"

class InactiveDatasetAccessException(val datasetId: String) : IllegalStateException(
    "INACTIVE_DATASET_ACCESS: $datasetId"
) {
    val reasonCode: String = "INACTIVE_DATASET_ACCESS"
}
