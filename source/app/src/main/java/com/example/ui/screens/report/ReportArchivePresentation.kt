package com.example.ui.screens.report

import com.example.data.local.entity.ReportInsight
import java.time.*
import java.time.temporal.TemporalAdjusters

enum class ArchivePeriod(val label: String) { WEEK("주간"), MONTH("월간"), ALL("전체") }
enum class ArchiveThumbnail { GOOD, WATCH, CARE, DEFAULT }

fun archiveThumbnail(score: Int?) = when (score) {
    in 80..100 -> ArchiveThumbnail.GOOD
    in 60..79 -> ArchiveThumbnail.WATCH
    in 0..59 -> ArchiveThumbnail.CARE
    else -> ArchiveThumbnail.DEFAULT
}

fun archiveGroups(insights: List<ReportInsight>, period: ArchivePeriod, now: ZonedDateTime): Map<LocalDate, List<ReportInsight>> {
    val today = now.toLocalDate()
    val start = when (period) {
        ArchivePeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        ArchivePeriod.MONTH -> today.withDayOfMonth(1)
        ArchivePeriod.ALL -> today
    }
    val end = if (period == ArchivePeriod.WEEK) start.plusWeeks(1) else start.plusMonths(1)
    val startMillis = start.atStartOfDay(now.zone).toInstant().toEpochMilli()
    val endMillis = end.atStartOfDay(now.zone).toInstant().toEpochMilli()
    return insights.filter { period == ArchivePeriod.ALL || it.timestamp >= startMillis && it.timestamp < endMillis }
        .sortedWith(compareByDescending<ReportInsight> { it.timestamp }.thenByDescending { it.id })
        .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(now.zone).toLocalDate() }
        .toSortedMap(reverseOrder())
}
