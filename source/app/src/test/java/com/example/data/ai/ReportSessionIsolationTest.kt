package com.example.data.ai

import org.junit.Assert.*
import org.junit.Test

class ReportSessionIsolationTest {
    @Test
    fun changingAccountsDoesNotExposePreviousReportLogs() {
        val a = GeminiReportSession()
        a.debugAgentLogs.value = "A private report details"
        val b = GeminiReportSession()
        assertEquals("", b.debugAgentLogs.value)
        assertNull(b.currentReport.value)
        b.clearAgentLogs()
        assertEquals("A private report details", a.debugAgentLogs.value)
    }
}
