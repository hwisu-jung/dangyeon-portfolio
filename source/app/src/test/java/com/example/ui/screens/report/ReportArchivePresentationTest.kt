package com.example.ui.screens.report

import com.example.data.local.entity.ReportInsight
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class ReportArchivePresentationTest {
    @Test fun scoreBoundaries() {
        val scores = listOf(null, -1, 0, 59, 60, 79, 80, 100, 101)
        assertEquals(listOf("DEFAULT", "DEFAULT", "CARE", "CARE", "WATCH", "WATCH", "GOOD", "GOOD", "DEFAULT"), scores.map { archiveThumbnail(it).name })
    }

    private fun row(id: Long, time: ZonedDateTime) = ReportInsight(id = id, date = "1999-01-01", timestamp = time.toInstant().toEpochMilli())

    @Test fun weekUsesCreationTimestampAndExclusiveEnd() {
        val now = ZonedDateTime.parse("2026-09-13T12:00:00+09:00[Asia/Seoul]")
        val start = now.toLocalDate().minusDays(6).atStartOfDay(now.zone)
        val rows = listOf(row(1, start.minusNanos(1_000_000)), row(2, start), row(3, start.plusWeeks(1)))
        assertEquals(listOf(2L), archiveGroups(rows, ArchivePeriod.WEEK, now).values.flatten().map { it.id })
        assertEquals(listOf(3L, 2L, 1L), archiveGroups(rows, ArchivePeriod.ALL, now).values.flatten().map { it.id })
    }

    @Test fun monthHandlesLeapYearAndDst() {
        for (date in listOf("2024-02-15T12:00:00+09:00[Asia/Seoul]", "2026-03-15T12:00:00-04:00[America/New_York]", "2026-12-31T12:00:00+09:00[Asia/Seoul]")) {
            val now = ZonedDateTime.parse(date)
            val start = now.toLocalDate().withDayOfMonth(1).atStartOfDay(now.zone)
            val end = start.plusMonths(1)
            val rows = listOf(row(1, start), row(2, end.minusNanos(1_000_000)), row(3, end))
            assertEquals(listOf(2L, 1L), archiveGroups(rows, ArchivePeriod.MONTH, now).values.flatten().map { it.id })
        }
    }
}
