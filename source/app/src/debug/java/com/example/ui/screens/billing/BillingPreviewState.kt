package com.example.ui.screens.billing

import android.os.Bundle

/** Entirely in-memory demo. Never receives an account container or a repository. */
data class BillingPreviewState(
    val page: BillingPage = BillingPage.PLUS,
    val history: List<BillingPage> = emptyList(),
    val signedIn: Boolean = true,
    val trial: TrialStatus = TrialStatus.AVAILABLE,
    val subscription: SubscriptionStatus = SubscriptionStatus.NONE,
    val plan: String = "monthly",
    val pointsProduct: String? = null,
    val balance: Int = 18,
    val reserved: Int = 1,
    val emptyHistory: Boolean = false,
    val exhausted: Boolean = false,
    val load: BillingLoad = BillingLoad.READY,
    val purchase: PurchaseStatus = PurchaseStatus.IDLE,
    val purchaseOutcome: PurchaseStatus = PurchaseStatus.COMPLETE,
    val pendingProduct: String? = null,
    val granted: Boolean = false,
    val restore: RestoreStatus = RestoreStatus.IDLE,
    val restoreOutcome: RestoreStatus = RestoreStatus.SUCCESS,
    val notice: BillingNotice = BillingNotice.NONE,
    val returnToUsage: Boolean = false,
    val message: String? = null,
) {
    fun navigate(target: BillingPage) = if (page == target) this else copy(page = target, history = history + page, purchase = PurchaseStatus.IDLE, notice = BillingNotice.NONE)
    fun back(): BillingPreviewState = when {
        notice != BillingNotice.NONE -> copy(notice = BillingNotice.NONE)
        history.isNotEmpty() -> copy(page = history.last(), history = history.dropLast(1), purchase = PurchaseStatus.IDLE,
            notice = if (returnToUsage) BillingNotice.INSUFFICIENT else BillingNotice.NONE, returnToUsage = false)
        else -> this
    }
    fun reduce(event: BillingEvent): BillingPreviewState = when (event) {
        is BillingEvent.Navigate -> navigate(event.page)
        is BillingEvent.SelectPlan -> copy(plan = event.id)
        is BillingEvent.SelectPoints -> copy(pointsProduct = event.id)
        is BillingEvent.Purchase -> if (!signedIn) copy(notice = BillingNotice.LOGIN) else
            copy(pendingProduct = event.productId, purchase = PurchaseStatus.VERIFYING, granted = false)
        BillingEvent.StartTrial -> if (!signedIn) copy(notice = BillingNotice.LOGIN) else copy(trial = TrialStatus.ACTIVE)
        BillingEvent.Login -> copy(signedIn = true, notice = BillingNotice.NONE, message = "샘플 계정으로 전환했어요. 원래 버튼을 다시 눌러 주세요.")
        BillingEvent.Back -> back()
        BillingEvent.RetryLoad -> copy(load = BillingLoad.READY)
        BillingEvent.RetryPurchase -> copy(purchase = PurchaseStatus.VERIFYING, purchaseOutcome = PurchaseStatus.COMPLETE)
        BillingEvent.AcknowledgePurchase -> if (returnToUsage && purchase == PurchaseStatus.COMPLETE) {
            copy(page = history.lastOrNull() ?: BillingPage.WALLET, history = history.dropLast(1), purchase = PurchaseStatus.IDLE,
                notice = BillingNotice.USE_POINTS, returnToUsage = false)
        } else copy(purchase = PurchaseStatus.IDLE)
        BillingEvent.Restore -> if (!signedIn) copy(notice = BillingNotice.LOGIN) else copy(restore = RestoreStatus.CHECKING)
        BillingEvent.Manage -> copy(notice = BillingNotice.MANAGE)
        BillingEvent.Support -> copy(notice = BillingNotice.SUPPORT)
        BillingEvent.DismissNotice -> copy(notice = BillingNotice.NONE)
        BillingEvent.OpenShopForUsage -> navigate(BillingPage.SHOP).copy(returnToUsage = true, pointsProduct = null)
        BillingEvent.ConfirmPointUse -> when {
            !signedIn -> copy(notice = BillingNotice.LOGIN)
            balance < 1 -> copy(notice = BillingNotice.INSUFFICIENT)
            notice != BillingNotice.USE_POINTS -> copy(notice = BillingNotice.USE_POINTS)
            else -> copy(notice = BillingNotice.NONE, message = "사용 확인 동작을 확인했어요. 실제 포인트 차감이나 AI 실행은 하지 않아요.")
        }
    }
    fun finishPurchase(): BillingPreviewState {
        if (purchase != PurchaseStatus.VERIFYING) return this
        if (purchaseOutcome != PurchaseStatus.COMPLETE) return copy(purchase = purchaseOutcome)
        if (granted) return copy(purchase = PurchaseStatus.COMPLETE)
        val points = when (pendingProduct) { "point_tier_10" -> 10; "point_tier_35" -> 35; "point_tier_65" -> 65; else -> 0 }
        return copy(purchase = PurchaseStatus.COMPLETE, granted = true, balance = balance + points,
            subscription = if (pendingProduct in listOf("monthly", "yearly")) SubscriptionStatus.ACTIVE else subscription)
    }
    private fun remaining(report: Boolean): String = when {
        subscription == SubscriptionStatus.HOLD -> "이용 보류"
        subscription == SubscriptionStatus.PAUSED -> "일시중지"
        subscription == SubscriptionStatus.EXPIRED -> "이용 종료"
        exhausted || trial == TrialStatus.ENDED && subscription == SubscriptionStatus.NONE -> "0회 남음"
        subscription != SubscriptionStatus.NONE -> if (report) "1회 남음" else "12회 남음"
        trial == TrialStatus.ACTIVE -> if (report) "2회 남음" else "1회 남음"
        else -> "체험 시작 전"
    }
    fun display() = BillingUiState(
        page = page, signedIn = signedIn, accountLabel = if (signedIn) "미리보기 계정 · demo@example.com" else "게스트 · 로그인이 필요해요",
        plans = listOf(BillingProduct("monthly", "월간", "6,900원", "매월 결제"), BillingProduct("yearly", "연간", "69,000원", "매년 결제 · 월간과 동일한 혜택")),
        pointProducts = listOf(BillingProduct("point_tier_10", "10P", "1,100원", "필요한 만큼 충전"), BillingProduct("point_tier_35", "35P", "3,300원", "필요한 만큼 충전"), BillingProduct("point_tier_65", "65P", "5,500원", "필요한 만큼 충전")),
        selectedPlanId = plan, selectedPointId = pointsProduct, trial = trial, trialDetail = "14일 남음 · 리포트 2회 · OCR 1회",
        subscription = subscription, subscriptionPlan = if (subscription == SubscriptionStatus.NONE) "이용 중인 구독이 없어요" else "당연 플러스 · ${if (plan == "monthly") "월간" else "연간"}",
        subscriptionDate = if (subscription == SubscriptionStatus.CANCELED || subscription == SubscriptionStatus.EXPIRED) "이용 종료일 · 2026.10.27 (샘플)" else "다음 갱신일 · 2026.10.27 (샘플)",
        renewalLabel = if (subscription == SubscriptionStatus.ACTIVE || subscription == SubscriptionStatus.GRACE) "자동 갱신 켜짐 (샘플)" else "자동 갱신 꺼짐 (샘플)",
        usages = listOf(
            BillingUsage("AI 리포트", remaining(true), if (subscription != SubscriptionStatus.NONE) "하루 1회 · 다음 이용량 갱신 09.28 (샘플)" else if (trial == TrialStatus.ACTIVE) "체험 기간 총 3회 · 10.11 종료 (샘플)" else "체험 기간 총 3회"),
            BillingUsage("처방전 OCR", remaining(false), if (subscription != SubscriptionStatus.NONE) "월 15회 · 다음 이용량 갱신 10.27 (샘플)" else if (trial == TrialStatus.ACTIVE) "체험 기간 총 1회 · 10.11 종료 (샘플)" else "체험 기간 총 1회")
        ), availablePoints = "${balance}P", reservedPoints = "${reserved}P",
        transactions = if (emptyHistory) emptyList() else listOf(BillingTransaction("1", "포인트 구매", "+10P", "2026.09.27 · 샘플"), BillingTransaction("2", "AI 리포트", "−1P", "2026.09.26 · 샘플"), BillingTransaction("3", "실패한 작업 예약 해제", "+1P", "2026.09.25 · 샘플")),
        load = load, purchase = purchase, restore = restore, notice = notice, pointActionAllowed = signedIn && balance > 0
    )
    fun save() = Bundle().apply {
        putString("page", page.name); putStringArrayList("history", ArrayList(history.map { it.name }))
        putBoolean("signedIn", signedIn); putString("trial", trial.name); putString("subscription", subscription.name)
        putString("plan", plan); putString("pointsProduct", pointsProduct); putInt("balance", balance); putInt("reserved", reserved)
        putBoolean("emptyHistory", emptyHistory); putBoolean("exhausted", exhausted); putString("load", load.name)
        putString("purchase", purchase.name); putString("outcome", purchaseOutcome.name); putString("pendingProduct", pendingProduct)
        putBoolean("granted", granted); putString("restore", restore.name); putString("restoreOutcome", restoreOutcome.name)
        putString("notice", notice.name); putBoolean("return", returnToUsage)
    }
    companion object {
        fun restore(b: Bundle) = BillingPreviewState(
            page = BillingPage.valueOf(b.getString("page")!!), history = b.getStringArrayList("history")!!.map { BillingPage.valueOf(it) },
            signedIn = b.getBoolean("signedIn"), trial = TrialStatus.valueOf(b.getString("trial")!!), subscription = SubscriptionStatus.valueOf(b.getString("subscription")!!),
            plan = b.getString("plan")!!, pointsProduct = b.getString("pointsProduct"), balance = b.getInt("balance"), reserved = b.getInt("reserved"),
            emptyHistory = b.getBoolean("emptyHistory"), exhausted = b.getBoolean("exhausted"), load = BillingLoad.valueOf(b.getString("load")!!),
            purchase = PurchaseStatus.valueOf(b.getString("purchase")!!), purchaseOutcome = PurchaseStatus.valueOf(b.getString("outcome")!!), pendingProduct = b.getString("pendingProduct"),
            granted = b.getBoolean("granted"), restore = RestoreStatus.valueOf(b.getString("restore")!!), restoreOutcome = RestoreStatus.valueOf(b.getString("restoreOutcome")!!),
            notice = BillingNotice.valueOf(b.getString("notice")!!), returnToUsage = b.getBoolean("return")
        )
    }
}
