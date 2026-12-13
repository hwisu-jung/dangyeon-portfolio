package com.example.data.clinical

import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseMeasurementRangesTest {
    @Test
    fun fastingAndPremealUseTheRecommendedRange() {
        assertEquals(GlucoseRangeAssessment.OUT_OF_RANGE, assessType2GlucoseRange(69, "공복"))
        assertEquals(GlucoseRangeAssessment.RECOMMENDED, assessType2GlucoseRange(70, "공복"))
        assertEquals(GlucoseRangeAssessment.RECOMMENDED, assessType2GlucoseRange(144, "식전"))
        assertEquals(GlucoseRangeAssessment.OUT_OF_RANGE, assessType2GlucoseRange(145, "식전"))
    }

    @Test
    fun postmealTwoHourRecordsDistinguishRecommendedAndAcceptableRanges() {
        assertEquals(GlucoseRangeAssessment.OUT_OF_RANGE, assessType2GlucoseRange(69, "식후 2시간"))
        assertEquals(GlucoseRangeAssessment.RECOMMENDED, assessType2GlucoseRange(144, "식후 2시간"))
        assertEquals(GlucoseRangeAssessment.ACCEPTABLE, assessType2GlucoseRange(145, "식후 2시간"))
        assertEquals(GlucoseRangeAssessment.ACCEPTABLE, assessType2GlucoseRange(160, "식후 2시간"))
        assertEquals(GlucoseRangeAssessment.OUT_OF_RANGE, assessType2GlucoseRange(161, "식후 2시간"))
    }

    @Test
    fun unclearMeasurementTypesAreNotClassifiedAsOutOfRange() {
        listOf("", "기타", "취침 전", "식후 1시간").forEach { measurementType ->
            assertEquals(
                GlucoseRangeAssessment.UNSPECIFIED,
                assessType2GlucoseRange(300, measurementType)
            )
        }
    }
}
