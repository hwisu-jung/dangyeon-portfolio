package com.example.ui.screens.billing

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*
import kotlinx.coroutines.delay

class BillingPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        setContent { YakSokDMTheme { BillingPreviewHost(onExit = ::finish) } }
    }
}

@Composable
fun BillingPreviewHost(onExit: () -> Unit) {
    var demo by rememberSaveable(stateSaver = Saver<BillingPreviewState, Bundle>(save = { it.save() }, restore = { BillingPreviewState.restore(it) })) { mutableStateOf(BillingPreviewState()) }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var previewFontScale by rememberSaveable { mutableStateOf(0f) }
    fun handle(event: BillingEvent) {
        if (event == BillingEvent.Back && demo.notice == BillingNotice.NONE && demo.history.isEmpty()) onExit()
        else demo = demo.reduce(event)
    }
    BackHandler { if (toolsOpen) toolsOpen = false else handle(BillingEvent.Back) }
    LaunchedEffect(demo.purchase) {
        if (demo.purchase == PurchaseStatus.VERIFYING) { delay(900); demo = demo.finishPurchase() }
    }
    LaunchedEffect(demo.restore) {
        if (demo.restore == RestoreStatus.CHECKING) { delay(900); demo = demo.copy(restore = demo.restoreOutcome) }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Surface(color = Slate100) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("미리보기 · 실제 결제 없음", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Slate700)
                TextButton(onClick = { toolsOpen = true }) { Text("상태 선택", color = AppleBlueDark) }
            }
        }
        Box(Modifier.weight(1f)) {
            val deviceDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(deviceDensity.density, if (previewFontScale == 0f) deviceDensity.fontScale else previewFontScale)) {
                BillingScreen(demo.display(), ::handle)
            }
        }
    }
    demo.message?.let { message ->
        AlertDialog(onDismissRequest = { demo = demo.copy(message = null) }, title = { Text("미리보기") }, text = { Text(message) }, confirmButton = {
            TextButton(onClick = { demo = demo.copy(message = null) }) { Text("확인") }
        })
    }
    if (toolsOpen) {
        AlertDialog(
            onDismissRequest = { toolsOpen = false }, title = { Text("검토할 상태 선택") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    fun choose(next: BillingPreviewState) { demo = next; toolsOpen = false }
                    listOf(0f, 1f, 1.3f, 2f).forEach { scale ->
                        PreviewOption(if (scale == 0f) "글꼴 · 기기 설정" else "글꼴 · ${scale}배") {
                            previewFontScale = scale; toolsOpen = false
                        }
                    }
                    PreviewOption("처음으로 · 체험 가능") { choose(BillingPreviewState()) }
                    PreviewOption("게스트") { choose(BillingPreviewState(signedIn = false)) }
                    PreviewOption("체험 이용 중") { choose(BillingPreviewState(trial = TrialStatus.ACTIVE)) }
                    PreviewOption("체험 종료") { choose(BillingPreviewState(trial = TrialStatus.ENDED)) }
                    BillingPage.entries.forEach { page -> PreviewOption("화면 · ${page.title}") { choose(demo.navigate(page)) } }
                    SubscriptionStatus.entries.filter { it != SubscriptionStatus.NONE }.forEach { status ->
                        PreviewOption("구독 · ${status.label}") { choose(BillingPreviewState(page = BillingPage.MANAGE, subscription = status, trial = TrialStatus.ENDED)) }
                    }
                    PreviewOption("구독 횟수 소진") { choose(BillingPreviewState(page = BillingPage.WALLET, subscription = SubscriptionStatus.ACTIVE, exhausted = true, notice = BillingNotice.LIMIT)) }
                    PreviewOption("포인트 부족 → 충전 → 복귀") { choose(BillingPreviewState(page = BillingPage.WALLET, balance = 0, notice = BillingNotice.INSUFFICIENT)) }
                    PreviewOption("빈 거래 내역") { choose(BillingPreviewState(page = BillingPage.WALLET, emptyHistory = true, balance = 0, reserved = 0)) }
                    PreviewOption("현재 화면 로딩") { choose(demo.copy(load = BillingLoad.LOADING)) }
                    PreviewOption("현재 화면 조회 실패") { choose(demo.copy(load = BillingLoad.ERROR)) }
                    PurchaseStatus.entries.filter { it != PurchaseStatus.IDLE && it != PurchaseStatus.VERIFYING }.forEach { result ->
                        PreviewOption("구매 결과 · ${when (result) { PurchaseStatus.PENDING -> "대기"; PurchaseStatus.COMPLETE -> "완료"; PurchaseStatus.FAILED -> "실패"; else -> "취소" }}") {
                            choose(BillingPreviewState(page = BillingPage.SHOP, pointsProduct = "point_tier_10", purchaseOutcome = result))
                        }
                    }
                    RestoreStatus.entries.filter { it != RestoreStatus.IDLE && it != RestoreStatus.CHECKING }.forEach { result ->
                        PreviewOption("복원 결과 · ${when (result) { RestoreStatus.SUCCESS -> "성공"; RestoreStatus.EMPTY -> "없음"; RestoreStatus.FAILED -> "실패"; else -> "계정 불일치" }}") {
                            choose(BillingPreviewState(page = BillingPage.MANAGE, restoreOutcome = result))
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { toolsOpen = false }) { Text("닫기") } }
        )
    }
}

@Composable private fun PreviewOption(label: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label, color = AppleBlueDark) }
}

@Preview(name = "플러스 가입", showBackground = true, widthDp = 360, heightDp = 800)
@Composable private fun PlusPreview() { YakSokDMTheme { BillingScreen(BillingPreviewState().display(), {}) } }
@Preview(name = "포인트 상점", showBackground = true, widthDp = 360, heightDp = 800)
@Composable private fun ShopPreview() { YakSokDMTheme { BillingScreen(BillingPreviewState(page = BillingPage.SHOP).display(), {}) } }
@Preview(name = "큰 글꼴", showBackground = true, widthDp = 320, heightDp = 800, fontScale = 2f)
@Composable private fun LargePreview() { YakSokDMTheme { BillingScreen(BillingPreviewState(page = BillingPage.WALLET).display(), {}) } }
