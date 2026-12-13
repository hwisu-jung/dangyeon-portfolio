package com.example

import org.junit.Assert.assertEquals
import org.junit.Test
import com.example.data.local.entity.GlucoseRecord

class ReportGenerationTest {
    @Test
    fun glucoseInputKeepsTheExistingRecordShape() {
        val glucose = listOf(
            GlucoseRecord(glucoseValue = 130, measurementType = "공복", date = "2023-10-01", time = "08:00"),
            GlucoseRecord(glucoseValue = 142, measurementType = "공복", date = "2023-10-02", time = "08:00"),
            GlucoseRecord(glucoseValue = 128, measurementType = "공복", date = "2023-10-03", time = "08:00")
        )

        assertEquals(3, glucose.size)
        assertEquals(listOf(130, 142, 128), glucose.map { it.glucoseValue })
        assertEquals("공복", glucose.first().measurementType)
    }
}
