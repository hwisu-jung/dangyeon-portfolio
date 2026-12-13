package com.example.data.clinical.diagnostic

import android.content.Context
import com.example.data.clinical.reference.common.AndroidAssetTextReader

class AndroidDiagnosticAssetLoader(
    private val context: Context
) {
    fun load(): DiagnosticReferenceRepository =
        DiagnosticReferenceRepository.fromJson(AndroidAssetTextReader(context).readText(ASSET_NAME))

    private companion object {
        const val ASSET_NAME = "diagnostic_reference_ranges.json"
    }
}
