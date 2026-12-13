package com.example.ui.screens.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillingScreen(state: BillingUiState, onEvent: (BillingEvent) -> Unit, modifier: Modifier = Modifier) {
    val scrollState = key(state.page) { rememberScrollState() }
    LaunchedEffect(state.purchase) {
        if (state.purchase != PurchaseStatus.IDLE) scrollState.animateScrollTo(0)
    }
    Scaffold(
        modifier = modifier,
        containerColor = BackgroundColor,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(state.page.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = { onEvent(BillingEvent.Back) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로가기")
                } },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor),
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        bottomBar = {
            if (state.load == BillingLoad.READY && state.purchase == PurchaseStatus.IDLE) {
                val product = when (state.page) {
                    BillingPage.PLUS -> state.plans.find { it.id == state.selectedPlanId }
                    BillingPage.SHOP -> state.pointProducts.find { it.id == state.selectedPointId }
                    else -> null
                }
                if (state.page == BillingPage.SHOP || (state.page == BillingPage.PLUS && state.subscription == SubscriptionStatus.NONE)) {
                    Surface(color = Color.White, shadowElevation = 4.dp) {
                        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            PrimaryAction(
                                if (product == null) { if (state.page == BillingPage.PLUS) "구독 상품을 확인해 주세요" else "포인트 상품을 선택해 주세요" } else if (state.page == BillingPage.PLUS)
                                    "${product.price} · ${product.label} 구독하기" else "${product.label} · ${product.price} 구매하기",
                                enabled = product != null,
                            ) { product?.let { onEvent(BillingEvent.Purchase(it.id)) } }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(scrollState)
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (state.load) {
                BillingLoad.LOADING -> BillingCard {
                    CircularProgressIndicator(color = AppleBlueDark, modifier = Modifier.size(32.dp))
                    Body("정보를 불러오는 중이에요")
                }
                BillingLoad.ERROR -> BillingCard {
                    SectionTitle("정보를 불러오지 못했어요")
                    Body("연결 상태를 확인하고 다시 시도해 주세요.")
                    PrimaryAction("다시 시도") { onEvent(BillingEvent.RetryLoad) }
                }
                BillingLoad.READY -> {
                    if (state.message.isNotBlank()) BillingCard { Body(state.message) }
                    if (state.verificationOnly) {
                        Body("구매 검증 테스트 · 포인트와 혜택은 지급되지 않아요.", emphasis = true)
                        SecondaryAction("상품 새로고침") { onEvent(BillingEvent.RetryLoad) }
                    }
                    if (state.purchase != PurchaseStatus.IDLE) PurchaseFeedback(state.purchase, onEvent)
                    when (state.page) {
                        BillingPage.PLUS -> PlusContent(state, onEvent)
                        BillingPage.SHOP -> ShopContent(state, onEvent)
                        BillingPage.WALLET -> WalletContent(state, onEvent)
                        BillingPage.MANAGE -> ManageContent(state, onEvent)
                    }
                }
            }
        }
    }
    if (state.notice != BillingNotice.NONE) {
        ModalBottomSheet(onDismissRequest = { onEvent(BillingEvent.DismissNotice) }, containerColor = Color.White) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (state.notice) {
                    BillingNotice.LOGIN -> {
                        SectionTitle("로그인하고 이어가세요")
                        Body("무료체험과 구매는 로그인 후 이용할 수 있어요.")
                        PrimaryAction("로그인하기") { onEvent(BillingEvent.Login) }
                    }
                    BillingNotice.LIMIT -> {
                        SectionTitle("이번 이용 횟수를 모두 사용했어요")
                        Body("포인트로 AI 리포트를 추가로 만들 수 있어요. 리포트 1회에 1P가 필요해요.")
                        PrimaryAction("포인트 이용 확인") { onEvent(BillingEvent.ConfirmPointUse) }
                        SecondaryAction("포인트 상점") { onEvent(BillingEvent.OpenShopForUsage) }
                    }
                    BillingNotice.INSUFFICIENT -> {
                        SectionTitle("포인트가 부족해요")
                        Body("리포트에 필요한 포인트는 1P예요. 충전 후 이 화면으로 돌아올게요.")
                        PrimaryAction("포인트 충전하기") { onEvent(BillingEvent.OpenShopForUsage) }
                    }
                    BillingNotice.USE_POINTS -> {
                        SectionTitle("1P로 리포트를 만들까요?")
                        Body("현재 사용 가능한 포인트 ${state.availablePoints}. 생성 요청 전에 사용 비용을 확인해 주세요.")
                        PrimaryAction("1P 사용 확인", state.pointActionAllowed) { onEvent(BillingEvent.ConfirmPointUse) }
                    }
                    BillingNotice.MANAGE -> { SectionTitle("구독 관리"); Body("실제 서비스에서는 Google Play 구독 관리로 연결됩니다. 현재는 화면 미리보기예요.") }
                    BillingNotice.SUPPORT -> { SectionTitle("문의하기"); Body("현재는 문의 화면 연결 전의 미리보기예요. 실제 문의는 전송되지 않아요.") }
                    BillingNotice.NONE -> Unit
                }
                SecondaryAction("닫기") { onEvent(BillingEvent.DismissNotice) }
            }
        }
    }
}

@Composable
private fun PlusContent(s: BillingUiState, event: (BillingEvent) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.ic_launcher_mascot_head_2d), null, Modifier.size(72.dp))
        Text("매일의 기록에\nAI의 도움을 더해요", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Slate900)
        Body("기본 기록은 계속 무료로, 필요한 도움은 내 방식대로.")
    }
    BillingCard {
        SectionTitle("플러스로 이용할 수 있어요")
        listOf("AI 리포트 하루 1회", "처방전 OCR 월 15회", "광고 없이 이용").forEach { text ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = AppleBlueDark, modifier = Modifier.size(24.dp))
                Text(text, style = MaterialTheme.typography.bodyLarge, color = Slate900)
            }
        }
        Body("구독 이용 횟수를 모두 쓰면 포인트로 추가 이용할 수 있어요.")
    }
    if (!s.verificationOnly) BillingCard(tinted = true) {
        SectionTitle(when (s.trial) { TrialStatus.AVAILABLE -> "먼저 21일 동안 경험해 보세요"; TrialStatus.ACTIVE -> "무료체험을 이용하고 있어요"; TrialStatus.ENDED -> "무료체험이 끝났어요" })
        Body(when (s.trial) { TrialStatus.AVAILABLE -> "AI 리포트 총 3회 · 처방전 OCR 총 1회"; TrialStatus.ACTIVE -> s.trialDetail; TrialStatus.ENDED -> "필요에 맞게 플러스 또는 포인트를 선택하세요." })
        Body("결제 등록 없이, 자동 결제 없이", emphasis = true)
        if (s.trial == TrialStatus.AVAILABLE && s.subscription == SubscriptionStatus.NONE)
            SecondaryAction("무료체험 시작") { event(BillingEvent.StartTrial) }
    }
    if (s.subscription == SubscriptionStatus.NONE) {
        SectionTitle("이용 기간을 선택하세요")
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.plans.forEach { p -> ProductCard(p, p.id == s.selectedPlanId) { event(BillingEvent.SelectPlan(p.id)) } }
        }
        Body("월간·연간 혜택은 같아요. 유료 구독은 선택한 주기로 자동 갱신되며, Google Play에서 관리할 수 있어요.")
    } else SecondaryAction("${s.subscription.label} · 구독 관리") { event(BillingEvent.Navigate(BillingPage.MANAGE)) }
    SecondaryAction("필요한 만큼 포인트로 이용하기") { event(BillingEvent.Navigate(BillingPage.SHOP)) }
    SecondaryAction("내 이용량·포인트") { event(BillingEvent.Navigate(BillingPage.WALLET)) }
}

@Composable
private fun ShopContent(s: BillingUiState, event: (BillingEvent) -> Unit) {
    BillingCard {
        Body(s.accountLabel)
        SectionTitle("사용 가능한 포인트")
        Price(s.availablePoints)
        Body("구독 없이도 필요한 만큼 이용할 수 있어요.")
    }
    SectionTitle("충전할 포인트를 선택하세요")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        s.pointProducts.forEach { p -> ProductCard(p, s.selectedPointId == p.id, s.purchase == PurchaseStatus.IDLE) { event(BillingEvent.SelectPoints(p.id)) } }
    }
    BillingCard {
        SectionTitle("포인트는 이렇게 사용해요")
        Body("AI 리포트 1회 · 1P")
        Body("처방전 OCR 1회 · 3P")
    }
    SecondaryAction("내 이용량·포인트") { event(BillingEvent.Navigate(BillingPage.WALLET)) }
}

@Composable
private fun WalletContent(s: BillingUiState, event: (BillingEvent) -> Unit) {
    BillingCard {
        SectionTitle("남은 AI 이용 횟수")
        s.usages.forEach { usage ->
            Text(usage.label, style = MaterialTheme.typography.titleMedium, color = Slate900)
            Price(usage.remaining)
            Body(usage.detail)
        }
        SecondaryAction("구독 관리") { event(BillingEvent.Navigate(BillingPage.MANAGE)) }
    }
    BillingCard {
        SectionTitle("내 포인트")
        Price("사용 가능 ${s.availablePoints}")
        Body("처리 중 ${s.reservedPoints}")
        PrimaryAction("포인트 충전") { event(BillingEvent.Navigate(BillingPage.SHOP)) }
    }
    SectionTitle("포인트 내역")
    BillingCard {
        if (s.transactions.isEmpty()) Body(if (s.verificationOnly) "포인트 내역은 아직 연결되지 않았어요" else "아직 포인트 내역이 없어요")
        s.transactions.forEachIndexed { index, tx ->
            if (index > 0) HorizontalDivider(color = Slate100)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${tx.title}  ${tx.amount}", style = MaterialTheme.typography.bodyLarge, color = Slate900, fontWeight = FontWeight.SemiBold)
                Body(tx.date)
            }
        }
    }
}

@Composable
private fun ManageContent(s: BillingUiState, event: (BillingEvent) -> Unit) {
    BillingCard {
        Body(if (s.verificationOnly) "구매 확인" else s.subscription.label, emphasis = true)
        SectionTitle(s.subscriptionPlan)
        Body(if (s.verificationOnly) "구매 복원으로 Google Play 구매를 다시 검증할 수 있어요. 혜택 지급은 아직 연결되지 않았어요." else s.subscription.description)
        if (s.verificationOnly) PrimaryAction("Google Play에서 구독 관리") { event(BillingEvent.Manage) }
        if (s.subscription != SubscriptionStatus.NONE) { Body(s.subscriptionDate); Body(s.renewalLabel) }
        if (s.subscription == SubscriptionStatus.NONE) PrimaryAction("플러스 살펴보기") { event(BillingEvent.Navigate(BillingPage.PLUS)) }
        else PrimaryAction("Google Play에서 구독 관리") { event(BillingEvent.Manage) }
    }
    BillingCard {
        SectionTitle("구매한 혜택이 보이지 않나요?")
        Body("현재 로그인 계정의 구매 내역을 확인해 주세요.")
        Body(s.accountLabel)
        SecondaryAction("구매 복원", s.restore != RestoreStatus.CHECKING) { event(BillingEvent.Restore) }
        if (s.restore != RestoreStatus.IDLE) {
            Body(when (s.restore) {
                RestoreStatus.CHECKING -> "구매 내역을 확인하고 있어요"
                RestoreStatus.SUCCESS -> "구매 내역 확인을 완료했어요"
                RestoreStatus.PENDING -> "결제 승인을 기다리는 구매가 있어요"
                RestoreStatus.EMPTY -> "복원할 구매 내역이 없어요"
                RestoreStatus.FAILED -> "확인하지 못했어요. 다시 시도해 주세요."
                RestoreStatus.CONFLICT -> "다른 계정에 연결된 구매예요. 구매한 계정을 확인해 주세요."
                else -> ""
            }, emphasis = true)
            if (s.restore == RestoreStatus.FAILED) SecondaryAction("다시 확인") { event(BillingEvent.Restore) }
        }
        SecondaryAction("문의하기") { event(BillingEvent.Support) }
    }
}

@Composable
private fun PurchaseFeedback(status: PurchaseStatus, event: (BillingEvent) -> Unit) {
    BillingCard(tinted = true) {
        SectionTitle(when (status) {
            PurchaseStatus.PENDING -> "결제 승인을 기다리고 있어요"
            PurchaseStatus.VERIFYING -> "구매를 확인하고 있어요"
            PurchaseStatus.VERIFIED -> "구매 검증을 완료했어요"
            PurchaseStatus.COMPLETE -> "구매가 완료됐어요"
            PurchaseStatus.FAILED -> "구매를 완료하지 못했어요"
            PurchaseStatus.CANCELED -> "구매를 취소했어요"
            else -> ""
        })
        when (status) {
            PurchaseStatus.PENDING, PurchaseStatus.VERIFYING -> { Body("결제 및 구매 상태를 확인하고 있어요."); SecondaryAction("다시 확인") { event(BillingEvent.RetryPurchase) }; SecondaryAction("문의하기") { event(BillingEvent.Support) } }
            PurchaseStatus.FAILED -> { PrimaryAction("구매 다시 확인") { event(BillingEvent.RetryPurchase) }; SecondaryAction("닫기") { event(BillingEvent.AcknowledgePurchase) } }
            PurchaseStatus.VERIFIED, PurchaseStatus.COMPLETE, PurchaseStatus.CANCELED -> PrimaryAction("확인") { event(BillingEvent.AcknowledgePurchase) }
            else -> Unit
        }
    }
}

@Composable
private fun ProductCard(p: BillingProduct, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        color = if (selected) Slate50 else Color.White,
        shape = RoundedCornerShape(18.dp), border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) AppleBlueDark else Slate200)
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.label, style = MaterialTheme.typography.titleMedium, color = Slate900)
                Price(p.price)
                Body(p.detail)
            }
            RadioButton(selected, onClick = null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = AppleBlueDark))
        }
    }
}

@Composable
private fun BillingCard(tinted: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = if (tinted) Slate50 else Color.White, shape = RoundedCornerShape(18.dp), border = if (tinted) BorderStroke(1.dp, Slate200) else null) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
@Composable private fun SectionTitle(text: String) { Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900) }
@Composable private fun Price(text: String) { Text(text, style = MaterialTheme.typography.headlineMedium, color = AppleBlueDark) }
@Composable private fun Body(text: String, emphasis: Boolean = false) { Text(text, style = MaterialTheme.typography.bodyMedium, color = if (emphasis) AppleBlueDark else Slate600, fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Normal) }
@Composable private fun PrimaryAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = AppleBlueDark), contentPadding = PaddingValues(16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}
@Composable private fun SecondaryAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = AppleBlueDark), contentPadding = PaddingValues(12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
