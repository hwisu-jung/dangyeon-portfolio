package com.example.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleSignInConfigTest {
    @Test fun developmentAndUnknownProjectsNeverUseProductionFallback() {
        for (project in listOf("example-firebase-development", "another-project", null)) {
            for (missing in listOf(null, "", "  ", "0")) {
                assertNull(resolveGoogleWebClientId(missing, project))
            }
        }
    }

    @Test fun configuredClientIsUsedAndExistingProductionFallbackIsPreserved() {
        assertEquals("development-client", resolveGoogleWebClientId("development-client", "example-firebase-development"))
        assertNotNull(resolveGoogleWebClientId(null, "example-firebase-project"))
    }
}
