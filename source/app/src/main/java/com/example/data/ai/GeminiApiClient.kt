package com.example.data.ai

import android.graphics.Bitmap
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Compatibility shell for legacy evaluation and dormant fallback code.
 *
 * Production AI requests are handled by BackendApiClient. This object never
 * reads an API key and never sends a direct request to Gemini.
 */
@Deprecated("Use BackendApiClient; direct Gemini calls are disabled")
object GeminiApiClient {
    const val model: String = "server-managed"

    fun isConfigured(): Boolean = false

    fun configurationMessage(): String =
        "직접 Gemini 호출은 비활성화되었습니다. AI 백엔드를 사용해 주세요."

    suspend fun generateStructured(
        @Suppress("UNUSED_PARAMETER") prompt: String,
        @Suppress("UNUSED_PARAMETER") schema: JsonObject,
        @Suppress("UNUSED_PARAMETER") image: Bitmap? = null,
        @Suppress("UNUSED_PARAMETER") systemInstruction: String? = null
    ): String = error(configurationMessage())

    suspend fun extractTextFromImage(
        @Suppress("UNUSED_PARAMETER") bitmap: Bitmap
    ): String = error(configurationMessage())

    suspend fun generateText(
        @Suppress("UNUSED_PARAMETER") prompt: String
    ): String = error(configurationMessage())
}

/** Kept only so old, unreachable parsing code continues to compile during cleanup. */
@Deprecated("Prescription recognition now uses the backend response contract")
object GeminiSchemas {
    val medicationList: JsonObject = buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("name", buildJsonObject { put("type", "string") })
                put("dosageAmount", buildJsonObject { put("type", "string") })
                put("dosageUnit", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("mg", "ml", "정").forEach { add(JsonPrimitive(it)) }
                    })
                })
                put("timing", buildJsonObject { put("type", "string") })
            })
            put("required", buildJsonArray {
                listOf("name", "dosageAmount", "dosageUnit", "timing")
                    .forEach { add(JsonPrimitive(it)) }
            })
            put("additionalProperties", false)
        })
    }
}
