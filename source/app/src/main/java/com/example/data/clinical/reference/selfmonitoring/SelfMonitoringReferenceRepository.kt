package com.example.data.clinical.reference.selfmonitoring

import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceLookupResult
import com.example.data.clinical.reference.common.SelfMonitoringRule

class SelfMonitoringReferenceRepository(catalog: ReferenceCatalog) {
    private val rulesById = catalog.selfMonitoring.populationVariants
        .flatMap { it.rules }
        .associateBy { it.ruleId }
    private val cgmRuleIds = catalog.cgm.rules.mapTo(mutableSetOf()) { it.ruleId }

    fun findRule(ruleId: String): ReferenceLookupResult<SelfMonitoringRule> =
        rulesById[ruleId]?.let { ReferenceLookupResult.Found(it) }
            ?: if (ruleId in cgmRuleIds) ReferenceLookupResult.DomainFailure(ruleId) else ReferenceLookupResult.NotFound(ruleId)
}
