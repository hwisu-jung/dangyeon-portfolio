package com.example.data.clinical.reference.common

import android.content.Context

class AndroidAssetTextReader(private val context: Context) {
    fun readText(assetPath: String): String =
        context.assets.open(assetPath).bufferedReader().use { it.readText() }
}
