package com.example.util

import android.graphics.Bitmap
import com.example.data.ai.GeminiApiClient

object OcrHelper {
    suspend fun extractTextFromBitmap(bitmap: Bitmap): String {
        return GeminiApiClient.extractTextFromImage(bitmap)
    }
}
