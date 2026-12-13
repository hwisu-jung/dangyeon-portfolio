package com.example.data.health

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthSummaryCalculatorTest {
    private val dayStart = Instant.parse("2026-09-15T00:00:00Z")
    private val dayEnd = Instant.parse("2026-09-16T00:00:00Z")

    @Test
    fun overlappingIntervalsAreMergedBeforeMinutesAreSummed() {
        val intervals = listOf(
            HealthTimeInterval(
                Instant.parse("2026-09-15T09:00:00Z"),
                Instant.parse("2026-09-15T09:40:00Z")
            ),
            HealthTimeInterval(
                Instant.parse("2026-09-15T09:30:00Z"),
                Instant.parse("2026-09-15T10:00:00Z")
            )
        )

        assertEquals(60, HealthSummaryCalculator.totalMinutesWithin(intervals, dayStart, dayEnd))
    }

    @Test
    fun intervalCrossingMidnightIsClippedToSelectedDay() {
        val intervals = listOf(
            HealthTimeInterval(
                Instant.parse("2026-09-14T23:30:00Z"),
                Instant.parse("2026-09-15T00:45:00Z")
            )
        )

        assertEquals(45, HealthSummaryCalculator.totalMinutesWithin(intervals, dayStart, dayEnd))
    }

    @Test
    fun emptyIntervalsReturnNoValue() {
        assertNull(HealthSummaryCalculator.totalMinutesWithin(emptyList(), dayStart, dayEnd))
    }

    @Test
    fun heartRateAverageRoundsToNearestBeat() {
        assertEquals(78L, HealthSummaryCalculator.averageHeartRate(listOf(70, 79, 84)))
        assertNull(HealthSummaryCalculator.averageHeartRate(emptyList()))
    }
}
