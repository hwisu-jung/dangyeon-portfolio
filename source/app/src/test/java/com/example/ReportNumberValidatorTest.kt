package com.example

import com.example.data.ai.DeterministicNumberValidator
import com.example.data.ai.GeminiReportDraft
import com.example.data.ai.ReportTone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportNumberValidatorTest {
    private val validator = DeterministicNumberValidator()

    @Test
    fun acceptsNumbersThatExistInOriginalOrReferenceSet() {
        val draft = GeminiReportDraft(
            title = "혈당 기록 요약",
            summary = "평균 혈당은 124 mg/dL입니다.",
            interpretation = "공복 목표 80–130 mg/dL과 대조했습니다.",
            actionItems = listOf("기록을 이어가세요."),
            tone = ReportTone.PRAISE
        )

        val result = validator.validate(draft, setOf("124", "80", "130"))

        assertTrue(result.passed)
        assertTrue(result.blockedNumbers.isEmpty())
    }

    @Test
    fun blocksHallucinatedNumber() {
        val draft = GeminiReportDraft(
            title = "혈당 기록 요약",
            summary = "평균 혈당은 999 mg/dL입니다.",
            interpretation = "공식 참고치와 비교했습니다.",
            actionItems = listOf("기록을 이어가세요."),
            tone = ReportTone.WARN
        )

        val result = validator.validate(draft, setOf("124", "80", "130"))

        assertFalse(result.passed)
        assertTrue("999" in result.blockedNumbers)
    }

    @Test
    fun ignoresDigitsEmbeddedInClinicalTermsAndIdentifiers() {
        val draft = GeminiReportDraft(
            title = "제2형 당뇨병 기록 요약",
            summary = "G70 기록과 glucose:G130, IDF2025 근거를 확인했습니다.",
            interpretation = "혈당은 70mg/dL입니다.",
            actionItems = listOf("기록을 이어가세요."),
            tone = ReportTone.PRAISE
        )

        val result = validator.validate(draft, setOf("2", "70"))

        assertTrue(result.passed)
        assertTrue(result.checkedNumbers.contains("70"))
        assertTrue(result.blockedNumbers.isEmpty())
    }

    @Test
    fun blocksNumbersAttachedToKoreanClinicalTerms() {
        val draft = GeminiReportDraft(
            title = "혈당 기록 요약",
            summary = "혈당999mg/dL와 공복혈당180mg/dL가 기록되었습니다.",
            interpretation = "입력 기록과 비교했습니다.",
            actionItems = listOf("기록을 확인하세요."),
            tone = ReportTone.WARN
        )

        val result = validator.validate(draft, setOf("124", "80", "130"))

        assertFalse(result.passed)
        assertTrue("999" in result.blockedNumbers)
        assertTrue("180" in result.blockedNumbers)
    }
}
