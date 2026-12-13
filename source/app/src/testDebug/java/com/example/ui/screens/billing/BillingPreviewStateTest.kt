package com.example.ui.screens.billing

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BillingPreviewStateTest {
    @Test fun guestMustLoginForTrialAndPurchase() {
        val guest = BillingPreviewState(signedIn = false)
        assertEquals(BillingNotice.LOGIN, guest.reduce(BillingEvent.StartTrial).notice)
        val purchase = guest.reduce(BillingEvent.Purchase("monthly"))
        assertEquals(BillingNotice.LOGIN, purchase.notice)
        assertEquals(PurchaseStatus.IDLE, purchase.purchase)
        assertEquals(SubscriptionStatus.NONE, purchase.subscription)
    }
    @Test fun rechargeReturnsToConfirmationWithoutConsumingPoints() {
        var demo = BillingPreviewState(page = BillingPage.WALLET, balance = 0, notice = BillingNotice.INSUFFICIENT)
        demo = demo.reduce(BillingEvent.OpenShopForUsage)
        assertEquals(BillingPage.SHOP, demo.page)
        assertNull(demo.pointsProduct)
        demo = demo.reduce(BillingEvent.SelectPoints("point_tier_10"))
            .reduce(BillingEvent.Purchase("point_tier_10"))
        assertEquals(0, demo.balance)
        assertEquals(PurchaseStatus.VERIFYING, demo.purchase)
        demo = demo.finishPurchase()
        assertEquals(10, demo.balance)
        assertEquals(10, demo.finishPurchase().balance)
        demo = demo.reduce(BillingEvent.AcknowledgePurchase)
        assertEquals(BillingPage.WALLET, demo.page)
        assertEquals(BillingNotice.USE_POINTS, demo.notice)
        assertEquals(10, demo.reduce(BillingEvent.ConfirmPointUse).balance)
    }
    @Test fun pendingFailureAndCancelDoNotGrantAndRetryGrantsOnce() {
        listOf(PurchaseStatus.PENDING, PurchaseStatus.FAILED, PurchaseStatus.CANCELED).forEach { status ->
            val demo = BillingPreviewState(balance = 0, purchaseOutcome = status)
                .reduce(BillingEvent.Purchase("point_tier_35")).finishPurchase()
            assertEquals(status, demo.purchase)
            assertEquals(0, demo.balance)
            val retried = demo.reduce(BillingEvent.RetryPurchase).finishPurchase()
            assertEquals(35, retried.balance)
            assertEquals(35, retried.reduce(BillingEvent.RetryPurchase).finishPurchase().balance)
        }
    }
    @Test fun rotationPreservesSelectionHistoryAndPendingPurchase() {
        val demo = BillingPreviewState().reduce(BillingEvent.SelectPlan("yearly"))
            .reduce(BillingEvent.Navigate(BillingPage.SHOP))
            .reduce(BillingEvent.SelectPoints("point_tier_65"))
            .reduce(BillingEvent.Purchase("point_tier_65"))
        val restored = BillingPreviewState.restore(demo.save())
        assertEquals(demo, restored)
        assertEquals(BillingPage.PLUS, restored.back().page)
    }
    @Test fun restoringDoesNotFabricateEntitlement() {
        val demo = BillingPreviewState().reduce(BillingEvent.Restore)
        assertEquals(RestoreStatus.CHECKING, demo.restore)
        assertEquals(SubscriptionStatus.NONE, demo.subscription)
    }
}
