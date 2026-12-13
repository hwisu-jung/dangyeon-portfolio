package com.example.ui.screens.billing

/** Display contracts only. Prices, dates and entitlements are supplied by the caller. */
enum class BillingPage(val title: String) {
    PLUS("당연 플러스"), SHOP("포인트 상점"), WALLET("내 이용량·포인트"), MANAGE("구독 관리")
}
enum class BillingLoad { READY, LOADING, ERROR }
enum class TrialStatus { AVAILABLE, ACTIVE, ENDED }
enum class PurchaseStatus { IDLE, PENDING, VERIFYING, VERIFIED, COMPLETE, FAILED, CANCELED }
enum class RestoreStatus { IDLE, CHECKING, SUCCESS, PENDING, EMPTY, FAILED, CONFLICT }
enum class SubscriptionStatus(val label: String, val description: String) {
    NONE("구독 전", "필요한 만큼 포인트로도 이용할 수 있어요."),
    ACTIVE("이용 중", "현재 플러스 혜택을 이용할 수 있어요."),
    CANCELED("해지 예약", "표시된 이용 종료일까지 혜택을 이용할 수 있어요."),
    GRACE("결제 확인 필요", "결제 수단을 확인해 주세요. 현재 이용 가능한 혜택은 아래에서 확인하세요."),
    HOLD("이용 보류", "결제 문제로 구독 이용이 보류되었어요."),
    PAUSED("일시중지", "구독이 일시중지되어 있어요."),
    EXPIRED("이용 종료", "기본 기록은 계속 무료로 이용할 수 있어요.")
}
enum class BillingNotice { NONE, LOGIN, LIMIT, INSUFFICIENT, USE_POINTS, MANAGE, SUPPORT }
data class BillingProduct(val id: String, val label: String, val price: String, val detail: String)
data class BillingUsage(val label: String, val remaining: String, val detail: String)
data class BillingTransaction(val id: String, val title: String, val amount: String, val date: String)
data class BillingUiState(
    val page: BillingPage = BillingPage.PLUS,
    val accountLabel: String,
    val signedIn: Boolean,
    val plans: List<BillingProduct>,
    val pointProducts: List<BillingProduct>,
    val selectedPlanId: String = "monthly",
    val selectedPointId: String? = null,
    val trial: TrialStatus = TrialStatus.AVAILABLE,
    val trialDetail: String,
    val subscription: SubscriptionStatus = SubscriptionStatus.NONE,
    val subscriptionPlan: String,
    val subscriptionDate: String,
    val renewalLabel: String,
    val usages: List<BillingUsage>,
    val availablePoints: String,
    val reservedPoints: String,
    val transactions: List<BillingTransaction>,
    val load: BillingLoad = BillingLoad.READY,
    val purchase: PurchaseStatus = PurchaseStatus.IDLE,
    val restore: RestoreStatus = RestoreStatus.IDLE,
    val notice: BillingNotice = BillingNotice.NONE,
    val pointActionAllowed: Boolean = false,
    val verificationOnly: Boolean = false,
    val message: String = "",
)
sealed interface BillingEvent {
    data class Navigate(val page: BillingPage) : BillingEvent
    data class SelectPlan(val id: String) : BillingEvent
    data class SelectPoints(val id: String) : BillingEvent
    data class Purchase(val productId: String) : BillingEvent
    data object Back : BillingEvent
    data object StartTrial : BillingEvent
    data object Login : BillingEvent
    data object RetryLoad : BillingEvent
    data object RetryPurchase : BillingEvent
    data object AcknowledgePurchase : BillingEvent
    data object Restore : BillingEvent
    data object Manage : BillingEvent
    data object Support : BillingEvent
    data object DismissNotice : BillingEvent
    data object OpenShopForUsage : BillingEvent
    data object ConfirmPointUse : BillingEvent
}
