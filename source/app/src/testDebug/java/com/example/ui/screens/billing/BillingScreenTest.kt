package com.example.ui.screens.billing

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.ui.theme.YakSokDMTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp")
class BillingScreenTest {
    @get:Rule val compose = createComposeRule()
    @Test fun monthlyDefaultAndAnnualSelectionUpdatePurchaseEvent() {
        var demo by mutableStateOf(BillingPreviewState())
        var purchase: String? = null
        compose.setContent { YakSokDMTheme { BillingScreen(demo.display(), { e ->
            if (e is BillingEvent.Purchase) purchase = e.productId else demo = demo.reduce(e)
        }) } }
        compose.onNodeWithText("6,900원 · 월간 구독하기").assertIsEnabled()
        compose.onNodeWithText("연간").performScrollTo().performClick()
        compose.onNodeWithText("69,000원 · 연간 구독하기").performClick()
        compose.runOnIdle { assertEquals("yearly", purchase) }
    }
    @Test fun pointSelectionRequiredAndCorrectProductEmitted() {
        var demo by mutableStateOf(BillingPreviewState(page = BillingPage.SHOP))
        var purchased: String? = null
        compose.setContent { YakSokDMTheme { BillingScreen(demo.display(), { e ->
            if (e is BillingEvent.Purchase) purchased = e.productId else demo = demo.reduce(e)
        }) } }
        compose.onNodeWithText("포인트 상품을 선택해 주세요").assertIsNotEnabled()
        compose.onNodeWithText("35P").performScrollTo().performClick()
        compose.onNodeWithText("35P · 3,300원 구매하기").performClick()
        compose.runOnIdle { assertEquals("point_tier_35", purchased) }
    }
    @Test fun verifyingDoesNotShowCompletionAndFailureCanRetry() {
        var demo by mutableStateOf(BillingPreviewState(page = BillingPage.SHOP, purchase = PurchaseStatus.VERIFYING))
        var retried = false
        compose.setContent { YakSokDMTheme { BillingScreen(demo.display(), { if (it == BillingEvent.RetryPurchase) retried = true }) } }
        compose.onNodeWithText("구매를 확인하고 있어요").assertExists()
        compose.onNodeWithText("구매가 완료됐어요").assertDoesNotExist()
        compose.runOnIdle { demo = demo.copy(purchase = PurchaseStatus.FAILED) }
        compose.onNodeWithText("구매 다시 확인").performClick()
        compose.runOnIdle { assertTrue(retried) }
    }
    @Test fun usageAndWalletUseDifferentUnits() {
        compose.setContent { YakSokDMTheme { BillingScreen(BillingPreviewState(page = BillingPage.WALLET, trial = TrialStatus.ACTIVE).display(), {}) } }
        compose.onNodeWithText("2회 남음").assertExists()
        compose.onNodeWithText("사용 가능 18P").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("처리 중 1P").assertExists()
    }
    @Test fun verifiedIsNotGrantCompleteAndDoesNotOfferTrial() {
        val state = BillingPreviewState(page = BillingPage.SHOP, purchase = PurchaseStatus.VERIFIED).display()
            .copy(verificationOnly = true)
        compose.setContent { YakSokDMTheme { BillingScreen(state, {}) } }
        compose.onNodeWithText("구매 검증을 완료했어요").assertExists()
        compose.onNodeWithText("구매가 완료됐어요").assertDoesNotExist()
        compose.onNodeWithText("무료체험 시작").assertDoesNotExist()
    }
    @Test fun pendingAndCanceledNeverEmitANewPurchase() {
        var state by mutableStateOf(BillingPreviewState(page = BillingPage.SHOP, purchase = PurchaseStatus.PENDING).display())
        val events = mutableListOf<BillingEvent>()
        compose.setContent { YakSokDMTheme { BillingScreen(state, events::add) } }
        compose.onNodeWithText("다시 확인").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(BillingEvent.RetryPurchase), events)
            state = state.copy(purchase = PurchaseStatus.CANCELED)
        }
        compose.onNodeWithText("확인").performScrollTo().performClick()
        compose.runOnIdle { assertFalse(events.any { it is BillingEvent.Purchase }) }
    }
}
