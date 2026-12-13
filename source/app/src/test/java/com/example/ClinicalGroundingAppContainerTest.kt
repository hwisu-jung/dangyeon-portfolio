package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.DefaultClinicalGroundingFacade
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClinicalGroundingAppContainerTest {
    @Test
    fun containerExposesOneLazyStableClinicalFacade() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val container: AppContainer = DefaultAppContainer(application)

        val first = container.clinicalGroundingFacade
        val second = container.clinicalGroundingFacade

        assertSame(first, second)
        assertTrue(first is DefaultClinicalGroundingFacade)
    }
}
