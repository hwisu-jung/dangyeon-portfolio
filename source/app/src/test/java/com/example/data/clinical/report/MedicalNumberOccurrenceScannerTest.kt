package com.example.data.clinical.report

import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.TargetComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicalNumberOccurrenceScannerTest {
    @Test
    fun scansFieldsAndActionItemsInStableOrder() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(
                title = "혈당 80mg/dL",
                summary = "80 mg/dL에서 15 g을 섭취하고 15분 뒤 확인",
                interpretation = "2026-08-23 검사 목록 1번",
                actionItems = listOf("인슐린 2단위 투여", "HbA1c 6.5%")
            )
        )

        assertEquals(
            listOf("80 mg/dL", "80 mg/dL", "15 g", "15 min", "2 U", "6.5 %"),
            occurrences.map { "${it.value} ${it.unit}" }
        )
        assertEquals(
            listOf(ReportBodyField.TITLE, ReportBodyField.SUMMARY, ReportBodyField.SUMMARY,
                ReportBodyField.SUMMARY, ReportBodyField.ACTION_ITEM, ReportBodyField.ACTION_ITEM),
            occurrences.map { it.field }
        )
        assertEquals(listOf(null, null, null, null, 0, 1), occurrences.map { it.actionItemIndex })
        assertEquals(listOf("title", "summary", "summary", "summary", "actionItems[0]", "actionItems[1]"), occurrences.map { it.fieldPath })
    }

    @Test
    fun indexesRepeatedNumbersWithinEachSelectedString() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(title = "첫 1 mg/dL 두 2 mg/dL", summary = "셋 3 mg/dL", actionItems = listOf("넷 4 mg/dL 다섯 5 mg/dL"))
        )

        assertEquals(listOf(0, 1), occurrences.filter { it.field == ReportBodyField.TITLE }.map { it.occurrenceIndex })
        assertEquals(listOf(0), occurrences.filter { it.field == ReportBodyField.SUMMARY }.map { it.occurrenceIndex })
        assertEquals(listOf(0, 1), occurrences.filter { it.field == ReportBodyField.ACTION_ITEM }.map { it.occurrenceIndex })
    }

    @Test
    fun resetsOccurrenceIndexBetweenActionItems() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(actionItems = listOf("첫 항목 1 mg/dL", "둘째 항목 2 mg/dL"))
        )

        assertEquals(listOf(0, 1), occurrences.map { it.actionItemIndex })
        assertEquals(listOf(0, 0), occurrences.map { it.occurrenceIndex })
    }

    @Test
    fun normalizesApprovedAndAttackUnitAliasesWithoutConvertingValues() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(title = "1 MG/DL 2 g 3 MIN 4분 5 u 6 IU 7단위 8%")
        )

        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8"), occurrences.map { it.value })
        assertEquals(listOf("mg/dL", "g", "min", "min", "U", "U", "U", "%"), occurrences.map { it.unit })
    }

    @Test
    fun signedLeadingDecimalAndCommaGroupedNumbersAreScannedAtomically() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(title = "-80 mg/dL, \u221280 mg/dL, .5 mg/dL, 1,000 mg/dL")
        )

        assertEquals(listOf("-80", "-80", "0.5", "1000"), occurrences.map { it.value })
        assertEquals(listOf("-80 mg/dL", "\u221280 mg/dL", ".5 mg/dL", "1,000 mg/dL"), occurrences.map { it.rawText })
        assertTrue(occurrences.none { it.malformedNumericCandidate })
    }

    @Test
    fun malformedUnitPairedNumbersNeverExposeAnApprovedPartialToken() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(title = "혈당 1,00 mg/dL, 1.2.80 mg/dL, 80..0 mg/dL")
        )

        assertEquals(listOf("1,00 mg/dL", "1.2.80 mg/dL", "80..0 mg/dL"), occurrences.map { it.rawText })
        assertEquals(listOf("1,00", "1.2.80", "80..0"), occurrences.map { it.value })
        assertTrue(occurrences.all { it.malformedNumericCandidate })
    }

    @Test
    fun ignoresDatesOrdinalsAndUnrelatedBareNumbers() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(interpretation = "2026-08-23 검사 목록 1번, 방 번호 999")
        )

        assertTrue(occurrences.isEmpty())
    }

    @Test
    fun marksClinicalBareNumbersAsUnverifiableCandidates() {
        val occurrences = MedicalNumberOccurrenceScanner.scan(
            report(title = "혈당 수치가 999입니다")
        )

        assertEquals(1, occurrences.size)
        assertEquals("999", occurrences.single().value)
        assertEquals("", occurrences.single().unit)
        assertEquals("999", occurrences.single().rawText)
        assertTrue(occurrences.single().bareClinicalCandidate)
        assertEquals(0, occurrences.single().occurrenceIndex)
    }

    private fun report(
        title: String = "",
        summary: String = "",
        interpretation: String = "",
        actionItems: List<String> = emptyList()
    ) = GeminiStructuredReport(
        title = title,
        summary = summary,
        interpretation = interpretation,
        actionItems = actionItems,
        numericClaims = emptyList(),
        clinicalAssertions = GeminiClinicalAssertions(
            contractVersion = "GROUNDING_V2",
            measurement = GroundedMeasurement(
                value = "80",
                unit = "mg/dL",
                domain = "SELF_MONITORING_CAPILLARY_GLUCOSE",
                measurementContext = SelfMonitoringMeasurementContext.FASTING,
                population = GroundedPopulation("ADULT", "GENERAL_OR_UNKNOWN", "UNKNOWN")
            ),
            evaluation = GroundedSelfMonitoringEvaluation(
                targetComparison = TargetComparison.NO_ACTIVE_TARGET,
                safetyAssessment = SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
                targetRuleId = null,
                safetyRuleId = null,
                sourceIds = emptyList(),
                individualizationCaution = "",
                targetCriterion = null,
                safetyCriteria = emptyList()
            ),
            guidance = emptyList(),
            sourceCitations = emptyList()
        )
    )
}
