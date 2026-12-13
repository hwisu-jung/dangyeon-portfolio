package com.example.data.auth

import android.app.Activity
import android.app.Application
import android.content.Intent
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GoogleSignInOutcomeTest {
    @Test fun canceledActivityPreservesTheGoogleConfigurationError() {
        val outcome = decodeGoogleSignInOutcome(
            Activity.RESULT_CANCELED,
            errorIntent(CommonStatusCodes.DEVELOPER_ERROR)
        ) as GoogleSignInOutcome.Failed

        assertEquals(10, outcome.googleStatusCode)
        assertTrue(outcome.message.contains("Google 오류: 10"))
        assertFalse(outcome.message.contains("취소"))
        assertFalse(outcome.message.contains("Web Client ID가 설정되지 않았습니다"))
    }

    @Test fun explicitGoogleCancellationRemainsCancellation() {
        val outcome = decodeGoogleSignInOutcome(
            Activity.RESULT_CANCELED,
            errorIntent(GoogleSignInStatusCodes.SIGN_IN_CANCELLED)
        ) as GoogleSignInOutcome.Failed

        assertEquals(12501, outcome.googleStatusCode)
        assertTrue(outcome.message.contains("취소"))
    }

    @Test fun networkErrorIsReadRegardlessOfTheActivityResult() {
        for (resultCode in listOf(Activity.RESULT_CANCELED, Activity.RESULT_OK)) {
            val outcome = decodeGoogleSignInOutcome(
                resultCode, errorIntent(CommonStatusCodes.NETWORK_ERROR)
            ) as GoogleSignInOutcome.Failed

            assertEquals(7, outcome.googleStatusCode)
            assertTrue(outcome.message.contains("네트워크"))
        }
    }

    @Test fun missingResultDoesNotClaimAGoogleErrorOrAuthenticate() {
        val outcome = decodeGoogleSignInOutcome(Activity.RESULT_CANCELED, null)
            as GoogleSignInOutcome.Failed

        assertEquals(null, outcome.googleStatusCode)
        assertTrue(outcome.message.contains("화면 반환값: 0"))
    }

    private fun errorIntent(code: Int) = Intent().putExtra("googleSignInStatus", Status(code))
}
