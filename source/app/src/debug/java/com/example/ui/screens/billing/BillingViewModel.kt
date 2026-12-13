package com.example.ui.screens.billing

import android.app.Activity
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.billing.*
import com.example.data.remote.BackendApiException
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An epoch prevents an old response being applied even after A -> B -> A login. */
internal class BillingSessionGate {
    var uid: String? = null; private set
    private var epoch = 0
    var purchase: Pair<String?, Int>? = null; private set
    fun change(uid: String?) { this.uid = uid; epoch++; purchase = null }
    fun capture() = uid to epoch
    fun accepts(session: Pair<String?, Int>) = session.first != null && session == capture()
    fun beginPurchase(): Pair<String?, Int>? {
        if (uid == null || purchase != null) return null
        return capture().also { purchase = it }
    }
    fun finishPurchase(session: Pair<String?, Int>?) { if (purchase == session) purchase = null }
}

sealed interface BillingEffect {
    data class Launch(val product: PlayProduct, val intent: PurchaseIntentResponse, val session: Pair<String?, Int>) : BillingEffect
    data object Login : BillingEffect
    data object Manage : BillingEffect
    data object Exit : BillingEffect
}

class BillingViewModel(application: android.app.Application) : ViewModel() {
    private val auth = FirebaseAuth.getInstance()
    private val gate = BillingSessionGate()
    private val gateway = PlayBillingGateway(application, PurchasesUpdatedListener(::onPurchases))
    private val effectsChannel = Channel<BillingEffect>(Channel.BUFFERED)
    val effects = effectsChannel.receiveAsFlow()
    private val _state = MutableStateFlow(initialState())
    val state = _state.asStateFlow()
    private var products = emptyList<PlayProduct>()
    private val connectionMutex = Mutex()
    private var loading = false
    private var restoring = false
    private var verifying = false
    private val authListener = FirebaseAuth.AuthStateListener {
        val uid = it.currentUser?.takeUnless { user -> user.isAnonymous }?.uid
        if (gate.uid != uid) {
            gate.change(uid)
            _state.value = initialState().copy(signedIn = uid != null, accountLabel = if (uid == null) "로그인이 필요해요" else "로그인한 계정")
            if (!loading) load()
        }
    }

    init {
        gate.change(auth.currentUser?.takeUnless { it.isAnonymous }?.uid)
        _state.value = initialState().copy(signedIn = gate.uid != null, accountLabel = if (gate.uid == null) "로그인이 필요해요" else "로그인한 계정")
        auth.addAuthStateListener(authListener)
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        _state.value = _state.value.copy(load = BillingLoad.LOADING)
        viewModelScope.launch {
            try {
                products = connectionMutex.withLock { gateway.products() }
                _state.value = _state.value.copy(load = BillingLoad.READY,
                    plans = products.filter { it.basePlanId != null }.map { it.display() },
                    pointProducts = products.filter { it.basePlanId == null }.map { it.display() },
                    message = if (products.size < 5) "일부 상품을 불러오지 못했어요. 상품 새로고침을 눌러 주세요." else "테스트 연결 단계입니다. 구매 검증 후에도 포인트·혜택은 지급되지 않습니다.")
                restore()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { _state.value = _state.value.copy(load = BillingLoad.ERROR) }
            finally { loading = false }
        }
    }

    fun handle(event: BillingEvent) {
        when (event) {
            is BillingEvent.Navigate -> _state.value = _state.value.copy(page = event.page)
            is BillingEvent.SelectPlan -> _state.value = _state.value.copy(selectedPlanId = event.id)
            is BillingEvent.SelectPoints -> _state.value = _state.value.copy(selectedPointId = event.id)
            is BillingEvent.Purchase -> buy(event.productId)
            BillingEvent.RetryLoad -> load()
            BillingEvent.Restore, BillingEvent.RetryPurchase -> if (gate.uid == null) {
                _state.value = _state.value.copy(notice = BillingNotice.LOGIN)
            } else restore()
            BillingEvent.AcknowledgePurchase -> _state.value = _state.value.copy(purchase = PurchaseStatus.IDLE)
            BillingEvent.Login -> effectsChannel.trySend(BillingEffect.Login)
            BillingEvent.Manage -> effectsChannel.trySend(BillingEffect.Manage)
            BillingEvent.Back -> if (_state.value.page != BillingPage.PLUS) _state.value = _state.value.copy(page = BillingPage.PLUS) else effectsChannel.trySend(BillingEffect.Exit)
            BillingEvent.DismissNotice -> _state.value = _state.value.copy(notice = BillingNotice.NONE)
            BillingEvent.OpenShopForUsage -> _state.value = _state.value.copy(page = BillingPage.SHOP)
            BillingEvent.Support -> _state.value = _state.value.copy(message = "문의는 더보기의 고객 지원에서 진행해 주세요.")
            BillingEvent.StartTrial, BillingEvent.ConfirmPointUse -> Unit
        }
    }

    private fun buy(id: String) {
        if (_state.value.purchase != PurchaseStatus.IDLE || restoring || verifying) return
        val session = gate.capture()
        val uid = session.first ?: run { _state.value = _state.value.copy(notice = BillingNotice.LOGIN); return }
        val product = products.find { it.id == id } ?: return
        if (gate.beginPurchase() == null) return
        _state.value = _state.value.copy(purchase = PurchaseStatus.VERIFYING, message = "구매를 준비하고 있어요.")
        viewModelScope.launch {
            try {
                val intent = BillingApi.intent(uid, product)
                if (gate.accepts(session)) effectsChannel.send(BillingEffect.Launch(product, intent, session))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (gate.accepts(session)) fail("구매를 시작하지 못했어요. 확인 후 다시 선택해 주세요.") }
        }
    }

    fun launch(activity: Activity, effect: BillingEffect.Launch) {
        if (!gate.accepts(effect.session) || gate.purchase != effect.session) return
        val result = gateway.launch(activity, effect.product, effect.intent)
        if (result.responseCode != BillingResponseCode.OK) onPurchases(result, null)
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        val session = gate.purchase ?: return
        if (!gate.accepts(session)) return
        when (result.responseCode) {
            BillingResponseCode.USER_CANCELED -> { gate.finishPurchase(session); _state.value = _state.value.copy(purchase = PurchaseStatus.CANCELED) }
            BillingResponseCode.ITEM_ALREADY_OWNED -> { gate.finishPurchase(session); restore() }
            BillingResponseCode.OK -> if (purchases.isNullOrEmpty()) fail("구매 내역을 다시 확인해 주세요.") else verify(purchases, session, false)
            else -> fail("결제를 진행하지 못했어요. 확인 후 상품을 다시 선택해 주세요.")
        }
    }

    fun restore() {
        if (restoring || verifying || gate.purchase != null) return
        val session = gate.capture()
        if (session.first == null) return
        restoring = true
        _state.value = _state.value.copy(restore = RestoreStatus.CHECKING)
        viewModelScope.launch {
            try {
                val purchases = connectionMutex.withLock { gateway.purchases() }
                if (gate.accepts(session)) verify(purchases, session, true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (gate.accepts(session)) _state.value = _state.value.copy(restore = RestoreStatus.FAILED) }
            finally { restoring = false; if (!gate.accepts(session)) restore() }
        }
    }

    private fun verify(purchases: List<Purchase>, session: Pair<String?, Int>, recovery: Boolean) {
        if (verifying || !gate.accepts(session)) return
        verifying = true
        viewModelScope.launch {
            var pending = false
            var valid = false
            var failed = false
            var conflict = false
            try {
                for (purchase in purchases.distinctBy { it.purchaseToken }) {
                    if (!gate.accepts(session)) return@launch
                    if (purchase.purchaseState == Purchase.PurchaseState.PENDING) { pending = true; continue }
                    if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) continue
                    val productId = purchase.products.singleOrNull()
                    if (productId == null) { failed = true; continue }
                    try {
                        val result = BillingApi.verify(session.first!!, productId, purchase.purchaseToken)
                        if (!gate.accepts(session)) return@launch
                        valid = valid || result.state == "VERIFIED"
                        pending = pending || result.state == "PENDING"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { failed = true; conflict = conflict || (error as? BackendApiException)?.errorCode == "PURCHASE_ACCOUNT_CONFLICT" }
                }
                if (gate.accepts(session)) _state.value = _state.value.copy(
                    purchase = when { failed -> PurchaseStatus.FAILED; pending -> PurchaseStatus.PENDING; valid -> PurchaseStatus.VERIFIED; else -> PurchaseStatus.IDLE },
                    restore = if (!recovery) _state.value.restore else when { conflict -> RestoreStatus.CONFLICT; failed -> RestoreStatus.FAILED; pending -> RestoreStatus.PENDING; valid -> RestoreStatus.SUCCESS; else -> RestoreStatus.EMPTY },
                    message = when { conflict -> "구매를 시작한 계정으로 로그인해 주세요."; failed -> "확인하지 못한 구매가 있어요. 구매 복원으로 다시 확인해 주세요."; pending -> "Google Play 결제 승인을 기다리고 있어요."; valid -> "구매 검증을 완료했어요. 포인트·혜택 지급은 아직 연결되지 않았어요."; else -> "현재 확인 가능한 구매가 없어요." })
            } finally { verifying = false; gate.finishPurchase(session); if (!gate.accepts(session)) restore() }
        }
    }

    private fun fail(message: String) {
        gate.finishPurchase(gate.purchase)
        _state.value = _state.value.copy(purchase = PurchaseStatus.FAILED, message = message)
    }
    override fun onCleared() { auth.removeAuthStateListener(authListener); gateway.close(); effectsChannel.close() }
}

private fun PlayProduct.display() = BillingProduct(id, label, price, when (period) { "P1M" -> "매월 자동 갱신"; "P1Y" -> "매년 자동 갱신"; "" -> "일회성 구매"; else -> period })
private fun initialState() = BillingUiState(
    accountLabel = "로그인이 필요해요", signedIn = false, plans = emptyList(), pointProducts = emptyList(),
    trialDetail = "아직 연결되지 않음", subscriptionPlan = "구매 검증만 제공", subscriptionDate = "", renewalLabel = "",
    usages = listOf(BillingUsage("이용량", "아직 연결되지 않음", "이번 단계에서는 혜택을 지급하거나 차감하지 않아요.")),
    availablePoints = "아직 연결되지 않음", reservedPoints = "아직 연결되지 않음", transactions = emptyList(), verificationOnly = true,
)
