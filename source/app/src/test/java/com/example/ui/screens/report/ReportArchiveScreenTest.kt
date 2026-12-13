package com.example.ui.screens.report

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.local.entity.ReportInsight
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReportArchiveScreenTest {
    @get:Rule val compose = createComposeRule()
    private val now = ZonedDateTime.parse("2026-09-13T12:00:00+09:00[Asia/Seoul]")

    @Test fun loadingThenEmptyHasPersistentTabs() {
        var state by mutableStateOf<ArchiveLoadState>(ArchiveLoadState.Loading)
        compose.setContent {
            var period by remember { mutableStateOf(ArchivePeriod.WEEK) }
            MaterialTheme { ReportArchiveContent(state, period, now, { period = it }) }
        }
        compose.onNodeWithText("아직 저장된 리포트가 없어요").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("리포트 불러오는 중")[0].assertIsDisplayed()
        compose.runOnIdle { state = ArchiveLoadState.Loaded(emptyList()) }
        for (tab in listOf("주간", "월간", "전체")) {
            compose.onNodeWithText(tab).performClick().assertIsSelected()
            compose.onNodeWithText("아직 저장된 리포트가 없어요").assertIsDisplayed()
        }
    }

    @Test fun cardsKeepHeightAndRemainClickable() {
        var clicks = 0
        compose.setContent {
            MaterialTheme { Column {
                ReportArchiveListCard(ReportInsight(title = "짧음", summary = "요약", score = 80)) { clicks++ }
                ReportArchiveListCard(ReportInsight(title = "아주 긴 제목 ".repeat(15), summary = "긴 요약 ".repeat(40), score = 59)) { clicks++ }
            } }
        }
        val cards = compose.onAllNodes(hasClickAction())
        cards.assertCountEquals(2)
        assertEquals(cards[0].fetchSemanticsNode().boundsInRoot.height, cards[1].fetchSemanticsNode().boundsInRoot.height, 1f)
        cards[0].performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun tabsFilterByCreationDate() {
        val rows = listOf(
            ReportInsight(id = 1, title = "이번 주", timestamp = now.toInstant().toEpochMilli()),
            ReportInsight(id = 2, title = "이전 주", timestamp = now.minusWeeks(1).toInstant().toEpochMilli()),
            ReportInsight(id = 3, title = "이전 달", timestamp = now.minusMonths(1).toInstant().toEpochMilli())
        )
        compose.setContent {
            var period by remember { mutableStateOf(ArchivePeriod.WEEK) }
            MaterialTheme { ReportArchiveContent(ArchiveLoadState.Loaded(rows), period, now, { period = it }) }
        }
        compose.onNodeWithText("이번 주").assertIsDisplayed()
        compose.onNodeWithText("이전 주").assertDoesNotExist()
        compose.onNodeWithText("월간").performClick()
        compose.onNodeWithText("이전 주").assertIsDisplayed()
        compose.onNodeWithText("이전 달").assertDoesNotExist()
        compose.onNodeWithText("전체").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("이전 달"))
        compose.onNodeWithText("이전 달").assertExists()
    }
}
