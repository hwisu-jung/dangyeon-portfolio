package com.example.data.billing

import com.example.data.remote.BackendApiClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PurchaseIntentRequest(val productId: String, val basePlanId: String? = null)
@Serializable
data class PurchaseIntentResponse(val intentId: String, val obfuscatedAccountId: String)
@Serializable
data class PurchaseVerifyRequest(val productId: String, val purchaseToken: String)
@Serializable
data class PurchaseVerification(
    val purchaseKey: String,
    val productId: String,
    val state: String,
    val basePlanId: String? = null,
    val subscriptionState: String? = null,
    val expiryTime: String? = null,
)

object BillingApi {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    suspend fun intent(uid: String, product: PlayProduct): PurchaseIntentResponse = json.decodeFromString(
        BackendApiClient.postBilling("/v1/billing/purchase-intents", uid,
            json.encodeToString(PurchaseIntentRequest(product.productId, product.basePlanId))))
    suspend fun verify(uid: String, productId: String, token: String): PurchaseVerification = json.decodeFromString(
        BackendApiClient.postBilling("/v1/billing/google-play/verify", uid,
            json.encodeToString(PurchaseVerifyRequest(productId, token))))
}
