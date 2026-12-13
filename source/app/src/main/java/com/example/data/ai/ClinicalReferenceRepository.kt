package com.example.data.ai

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ClinicalReferenceSource(
    val title: String,
    val publisher: String,
    val publishedYear: Int,
    val sourceUrl: String
)

@Serializable
data class ClinicalReferenceEntry(
    val key: String,
    val label: String,
    val measurementTypes: List<String>,
    val referenceValue: String,
    val unit: String,
    val lowerInclusive: Double? = null,
    val upperInclusive: Double? = null,
    val upperExclusive: Double? = null,
    /** One-based page number shown by a standard PDF viewer. */
    val page: Int,
    /** Page number printed inside the two-page-spread booklet. */
    val printedPage: Int? = null,
    val statement: String
)

@Serializable
data class ClinicalReferenceCatalog(
    val catalogVersion: Int,
    val source: ClinicalReferenceSource,
    val entries: List<ClinicalReferenceEntry>
)

/** Key lookup only: the clinical items are fixed, so no vector search is used. */
object ClinicalReferenceRepository {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cached: ClinicalReferenceCatalog? = null

    fun load(context: Context): ClinicalReferenceCatalog {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: context.assets.open("clinical_references.json").bufferedReader().use { reader ->
                json.decodeFromString<ClinicalReferenceCatalog>(reader.readText()).also { cached = it }
            }
        }
    }
}
