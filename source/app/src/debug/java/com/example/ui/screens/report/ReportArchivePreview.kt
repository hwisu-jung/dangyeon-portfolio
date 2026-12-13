package com.example.ui.screens.report

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.data.local.entity.ReportInsight
import com.example.ui.theme.YakSokDMTheme
import java.time.ZonedDateTime

@Preview(name = "서재 · 기본 글꼴", widthDp = 411, heightDp = 950, showBackground = true)
@Preview(name = "서재 · 확대 글꼴", widthDp = 411, heightDp = 1100, fontScale = 1.5f, showBackground = true)
@Composable
private fun ReportArchivePreview() {
    val now = ZonedDateTime.parse("2026-09-13T12:00:00+09:00[Asia/Seoul]")
    val rows = listOf(90, 70, 40, null).mapIndexed { index, score ->
        ReportInsight(id = index.toLong(), score = score, periodDays = 7,
            timestamp = now.minusMinutes(index.toLong()).toInstant().toEpochMilli(),
            title = if (index == 0) "주간 건강 요약" else "생활 리듬과 건강 기록을 확인하는 긴 제목",
            summary = if (index == 3) "" else "최근 기록을 바탕으로 혈당과 수면, 생활 습관을 확인했어요. ".repeat(index + 1))
    }
    YakSokDMTheme {
        ReportArchiveContent(ArchiveLoadState.Loaded(rows), ArchivePeriod.WEEK, now, {})
    }
}

@Preview(name = "서재 · 로딩", widthDp = 411, heightDp = 850, showBackground = true)
@Composable
private fun ReportArchiveLoadingPreview() {
    YakSokDMTheme { ReportArchiveContent(ArchiveLoadState.Loading, ArchivePeriod.WEEK, ZonedDateTime.now(), {}) }
}
