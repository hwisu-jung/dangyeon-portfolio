package com.example.ui.screens.billing

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.ui.theme.YakSokDMTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BillingVisualTest {
    @get:Rule val compose = createComposeRule()
    private fun render(page: BillingPage, scale: Float = 1f, width: Int = 360) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                YakSokDMTheme {
                    BillingScreen(BillingPreviewState(page = page, trial = TrialStatus.ACTIVE).display(), {}, Modifier.width(width.dp).fillMaxHeight())
                }
            }
        }
        if (page == BillingPage.SHOP) compose.onNodeWithText("포인트 상품을 선택해 주세요").assertIsDisplayed()
        if (page == BillingPage.PLUS) compose.onNodeWithText("6,900원 · 월간 구독하기").assertIsDisplayed()
        val file = File("build/reports/payment-ui/${page.name.lowercase()}-$width-$scale.png")
        file.parentFile.mkdirs()
        compose.onRoot().captureRoboImage(file)
    }
    @Test fun plus() = render(BillingPage.PLUS)
    @Test fun shop() = render(BillingPage.SHOP)
    @Test fun wallet() = render(BillingPage.WALLET)
    @Test fun manage() = render(BillingPage.MANAGE)
    @Test fun smallPhoneLargeFont() = render(BillingPage.PLUS, 2f, 320)
    @Test fun shopFont130() = render(BillingPage.SHOP, 1.3f, 320)
}
