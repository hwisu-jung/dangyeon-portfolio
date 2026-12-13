package com.example.ui.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiTransferConsentDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dismissDoesNotTransmitAndReopeningRequiresAnotherExplicitConsent() {
        var pending by mutableStateOf(true)
        var transmissions = 0
        compose.setContent {
            MaterialTheme {
                if (pending) AiTransferConsentDialog(
                    purpose = AiTransferPurpose.REPORT,
                    onConfirm = { pending = false; transmissions++ },
                    onDismiss = { pending = false }
                )
            }
        }
        compose.runOnIdle { assertEquals(0, transmissions) }
        compose.onNodeWithText("전송 안 함").performClick()
        compose.runOnIdle { assertEquals(0, transmissions); pending = true }
        compose.onNodeWithText("동의하고 전송").performClick()
        compose.runOnIdle { assertEquals(1, transmissions); pending = true }
        compose.onNodeWithText("전송 안 함").performClick()
        compose.runOnIdle { assertEquals(1, transmissions) }
    }

    @Test fun prescriptionConsentIdentifiesPhotosAndExternalProcessors() {
        compose.setContent {
            MaterialTheme { AiTransferConsentDialog(AiTransferPurpose.PRESCRIPTION, {}, {}) }
        }
        compose.onNodeWithText("선택한 처방전·약 봉투 사진", substring = true).assertExists()
        compose.onNodeWithText("Cloudflare", substring = true).assertExists()
        compose.onNodeWithText("Google Gemini", substring = true).assertExists()
        compose.onNodeWithText("동의하고 전송").assertIsDisplayed()
    }
}
