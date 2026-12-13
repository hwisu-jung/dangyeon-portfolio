package com.example.data.clinical.reference.guidance

import com.example.data.clinical.reference.common.ContextualGuidance
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceLookupResult

class ContextualGuidanceRepository(catalog: ReferenceCatalog) {
    private val guidanceById = catalog.contextualGuidance.guidance.associateBy { it.guidanceId }

    fun findGuidance(guidanceId: String): ReferenceLookupResult<ContextualGuidance> =
        guidanceById[guidanceId]?.let { ReferenceLookupResult.Found(it) } ?: ReferenceLookupResult.NotFound(guidanceId)
}
