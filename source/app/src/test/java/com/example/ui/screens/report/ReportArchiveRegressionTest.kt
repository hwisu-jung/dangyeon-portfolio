package com.example.ui.screens.report

import android.app.Application
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.ai.ReportPayload
import com.example.data.ai.ReportTone
import com.example.data.local.entity.ReportInsight
import com.example.ui.theme.YakSokDMTheme
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h1100dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportArchiveRegressionTest {
    @get:Rule val compose = createComposeRule()

    private val legacy = ReportInsight(id = 1, title = "통합 리포트", summary = "저장된 요약",
        actionPlan = Json.encodeToString(ReportPayload.serializer(), ReportPayload(
            tone = ReportTone.ENCOURAGE, urgentDomain = null, findings = emptyList(),
            metric1 = null, metric2 = null, tips = emptyList())))
    private val grounded = legacy.copy(id = 2, type = "GROUNDED_REPORT_TEST", actionPlan =
        Json.encodeToString(GroundedReportUiModel.serializer(), GroundedReportUiModel(
            periodDays = 7, headline = "검증 리포트", summary = "검증된 요약", totalRecordCount = 0,
            evidence = emptyList(), actions = emptyList(), doctorQuestions = emptyList(),
            doctorBriefText = "진료 참고", missingRecordTypes = emptyList(), checkedNumbers = emptyList())))

    private fun opensAndCloses(report: ReportInsight, archive: Boolean) {
        compose.setContent { YakSokDMTheme { ArchiveInsightCard(report, matchMedicationCardStyle = !archive, archiveListStyle = archive) } }
        compose.onNodeWithText(report.title).performClick()
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText(report.title).assertIsDisplayed()
    }

    @Test fun integratedDetailStillOpensAndCloses() = opensAndCloses(legacy, true)
    @Test fun groundedDetailStillOpensAndCloses() = opensAndCloses(grounded, true)
    @Test fun calendarCardStillOpensAndCloses() = opensAndCloses(legacy, false)

    private fun renderCards(fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                YakSokDMTheme {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        listOf(90, 70, 40, null).forEachIndexed { i, score ->
                            ReportArchiveListCard(legacy.copy(id = i.toLong(), score = score, periodDays = 7,
                                timestamp = 1789254000000,
                                title = if (i == 0) "주간 건강 요약" else "생활 리듬과 건강 기록을 확인하는 긴 제목",
                                summary = if (i == 3) "" else "최근 기록을 바탕으로 혈당과 수면, 생활 습관을 확인했어요. ".repeat(i + 1))) {}
                        }
                    }
                }
            }
        }
        val cards = compose.onAllNodes(hasClickAction())
        cards.assertCountEquals(4)
        val height = cards[0].fetchSemanticsNode().boundsInRoot.height
        for (index in 1..3) assertEquals(height, cards[index].fetchSemanticsNode().boundsInRoot.height, 1f)
        listOf("양호", "주의", "관리 필요", "기본 리포트").forEach { compose.onNodeWithContentDescription(it).assertExists() }
        listOf("양호", "주의", "관리 필요", "기본").forEach { compose.onNodeWithText(it).assertExists() }
        val output = File("build/reports/report-archive/cards-$fontScale.png")
        output.parentFile?.mkdirs()
        compose.onRoot().captureRoboImage(output)
    }

    @Test fun normalFontCards() = renderCards(1f)
    @Test fun enlargedFontCards() = renderCards(1.5f)
}
