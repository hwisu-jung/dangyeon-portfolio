package com.example.data.clinical.reference.cgm

import com.example.data.clinical.reference.common.CgmRule
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceLookupResult

class CgmReferenceRepository(catalog: ReferenceCatalog) {
    private val rulesById = catalog.cgm.rules.associateBy { it.ruleId }
    private val selfMonitoringRuleIds = catalog.selfMonitoring.populationVariants
        .flatMap { it.rules }
        .mapTo(mutableSetOf()) { it.ruleId }

    fun findRule(ruleId: String): ReferenceLookupResult<CgmRule> =
        rulesById[ruleId]?.let { ReferenceLookupResult.Found(it) }
            ?: if (ruleId in selfMonitoringRuleIds) ReferenceLookupResult.DomainFailure(ruleId) else ReferenceLookupResult.NotFound(ruleId)
}
