package com.example.data.clinical.diagnostic

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AndroidDiagnosticAssetLoaderTest {
    @Test
    fun loadsAndValidatesPackagedDiagnosticDataset() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val repository = AndroidDiagnosticAssetLoader(context).load()

        assertEquals(3, repository.dataset.tests.size)
        assertEquals(9, repository.dataset.tests.sumOf { it.rules.size })
        assertEquals(1, repository.dataset.sources.size)
        assertTrue(repository.findTest("hba1c") is DiagnosticLookupResult.Found<*>)
    }
}
