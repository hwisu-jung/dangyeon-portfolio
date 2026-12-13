package com.example.data.health

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class HealthTimeInterval(
    val start: Instant,
    val end: Instant
)

internal object HealthSummaryCalculator {
    fun totalMinutesWithin(
        intervals: List<HealthTimeInterval>,
        rangeStart: Instant,
        rangeEnd: Instant
    ): Int? {
        val clipped = intervals.mapNotNull { interval ->
            val start = maxOf(interval.start, rangeStart)
            val end = minOf(interval.end, rangeEnd)
            if (end > start) HealthTimeInterval(start, end) else null
        }.sortedBy { it.start }

        if (clipped.isEmpty()) return null

        val merged = mutableListOf<HealthTimeInterval>()
        clipped.forEach { interval ->
            val previous = merged.lastOrNull()
            if (previous == null || interval.start > previous.end) {
                merged += interval
            } else if (interval.end > previous.end) {
                merged[merged.lastIndex] = previous.copy(end = interval.end)
            }
        }

        val totalSeconds = merged.sumOf { Duration.between(it.start, it.end).seconds }
        return (totalSeconds / 60.0).roundToInt().coerceAtLeast(0)
    }

    fun averageHeartRate(samples: List<Long>): Long? =
        samples.takeIf { it.isNotEmpty() }?.average()?.roundToLong()
}
