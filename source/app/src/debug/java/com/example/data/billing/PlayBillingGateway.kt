package com.example.data.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val PLUS_PRODUCT = "sub_dangyeon_plus"
val POINT_PRODUCTS = listOf("point_tier_10", "point_tier_35", "point_tier_65")

data class PlayProduct(
    val id: String,
    val productId: String,
    val basePlanId: String?,
    val label: String,
    val price: String,
    val period: String,
    val details: ProductDetails,
    val offerToken: String?,
)

class PlayBillingException(val responseCode: Int) : Exception("Google Play 연결을 확인해 주세요. ($responseCode)")

class PlayBillingGateway(context: Context, listener: PurchasesUpdatedListener) {
    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener(listener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    suspend fun connect() {
        if (client.isReady) return
        suspendCancellableCoroutine<Unit> { continuation ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (!continuation.isActive) return
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) continuation.resume(Unit)
                    else continuation.resumeWithException(PlayBillingException(result.responseCode))
                }
                override fun onBillingServiceDisconnected() {
                    if (continuation.isActive) continuation.resumeWithException(PlayBillingException(BillingClient.BillingResponseCode.SERVICE_DISCONNECTED))
                }
            })
        }
    }

    private suspend fun details(type: String, ids: List<String>): List<ProductDetails> = suspendCancellableCoroutine { continuation ->
        val params = QueryProductDetailsParams.newBuilder().setProductList(ids.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build()
        }).build()
        client.queryProductDetailsAsync(params) { result, response ->
            if (continuation.isActive) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) continuation.resume(response.productDetailsList)
                else continuation.resumeWithException(PlayBillingException(result.responseCode))
            }
        }
    }

    suspend fun products(): List<PlayProduct> {
        connect()
        val subscriptions = details(BillingClient.ProductType.SUBS, listOf(PLUS_PRODUCT)).flatMap { product ->
            listOf("monthly", "yearly").mapNotNull { plan ->
                val offer = product.subscriptionOfferDetails?.singleOrNull { it.basePlanId == plan && it.offerId == null } ?: return@mapNotNull null
                val phase = offer.pricingPhases.pricingPhaseList.singleOrNull() ?: return@mapNotNull null
                PlayProduct(plan, product.productId, plan, if (plan == "monthly") "월간" else "연간",
                    phase.formattedPrice, phase.billingPeriod, product, offer.offerToken)
            }
        }
        val points = details(BillingClient.ProductType.INAPP, POINT_PRODUCTS).mapNotNull { product ->
            // No discounts, rentals, or preorder offers in this initial catalog.
            val offer = product.oneTimePurchaseOfferDetailsList?.singleOrNull { it.offerId == null && it.rentalDetails == null && it.preorderDetails == null }
                ?: return@mapNotNull null
            PlayProduct(product.productId, product.productId, null, product.productId.removePrefix("point_tier_") + "P",
                offer.formattedPrice, "", product, offer.offerToken)
        }
        return subscriptions + points
    }

    fun launch(activity: Activity, product: PlayProduct, intent: PurchaseIntentResponse): BillingResult {
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product.details)
        product.offerToken?.let(item::setOfferToken)
        return client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(item.build()))
            .setObfuscatedAccountId(intent.obfuscatedAccountId)
            .setObfuscatedProfileId(intent.intentId).build())
    }

    suspend fun purchases(): List<Purchase> {
        connect()
        return (owned(BillingClient.ProductType.INAPP) + owned(BillingClient.ProductType.SUBS)).distinctBy { it.purchaseToken }
    }

    private suspend fun owned(type: String): List<Purchase> = suspendCancellableCoroutine { continuation ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
            if (continuation.isActive) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) continuation.resume(purchases)
                else continuation.resumeWithException(PlayBillingException(result.responseCode))
            }
        }
    }

    fun close() = client.endConnection()
}
