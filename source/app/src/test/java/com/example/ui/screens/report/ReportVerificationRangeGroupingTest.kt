package com.example.ui.screens.report

import com.example.data.ai.ReportNumberMatch
import com.example.data.ai.ReportNumberSourceType
import com.example.data.ai.ReportNumericVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportVerificationRangeGroupingTest {
    @Test
    fun sameNumericRangeRemainsSeparatedByMeasurementCondition() {
        val fasting = reference(
            label = "제2형 성인 공복혈당 일반 목표",
            range = "70–144"
        )
        val premeal = reference(
            label = "제2형 성인 식전혈당 일반 목표",
            range = "70–144"
        )
        val postmealRecommended = reference(
            label = "제2형 성인 식후 2시간 선호 목표",
            range = "70–144"
        )
        val postmealAcceptable = reference(
            label = "제2형 성인 식후 2시간 허용 목표",
            range = "70–160"
        )

        val grouped = listOf(
            verification("70", fasting, premeal, postmealRecommended, postmealAcceptable),
            verification("144", fasting, premeal, postmealRecommended),
            verification("160", postmealAcceptable)
        ).groupConditionSpecificBloodGlucoseRanges()

        assertEquals(3, grouped.size)
        assertEquals(
            setOf(
                "공복·식전 권장 혈당 범위" to "70-144 mg/dL",
                "식후 2시간 권장 혈당 범위" to "70-144 mg/dL",
                "식후 2시간 허용 혈당 범위" to "70-160 mg/dL"
            ),
            grouped.map { it.toVerificationDisplay().let { display -> display.description to display.value } }.toSet()
        )
        assertEquals(
            2,
            grouped.single { it.toVerificationDisplay().description == "공복·식전 권장 혈당 범위" }.matches.size
        )
    }

    @Test
    fun nonReferenceMatchesRemainAfterReferenceRangesAreGrouped() {
        val userRecord = ReportNumberMatch(
            sourceType = ReportNumberSourceType.USER_RECORD,
            label = "공복 기록",
            detail = "2026-09-06 07:00에 입력한 70 mg/dL"
        )
        val grouped = listOf(
            verification(
                "70",
                userRecord,
                reference("제2형 성인 공복혈당 일반 목표", "70–144")
            )
        ).groupConditionSpecificBloodGlucoseRanges()

        assertEquals(2, grouped.size)
        assertTrue(grouped.any { it.value == "70" && it.matches == listOf(userRecord) })
        assertTrue(grouped.any { it.value == "70-144" })
    }

    private fun verification(value: String, vararg matches: ReportNumberMatch) =
        ReportNumericVerification(value = value, occurrenceCount = 1, matches = matches.toList())

    private fun reference(label: String, range: String) = ReportNumberMatch(
        sourceType = ReportNumberSourceType.REFERENCE_JSON,
        label = label,
        detail = "앱에 저장된 진료지침 참고치 $range mg/dL",
        sourcePage = 41
    )
}
