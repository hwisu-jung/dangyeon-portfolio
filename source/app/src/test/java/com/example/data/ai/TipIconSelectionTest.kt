package com.example.data.ai

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TipIconSelectionTest {

    @Test
    fun `Gemini가 선택한 아이콘 키를 그대로 사용한다`() {
        val tip = tip(
            domain = ReportDomain.ENDOCRINE,
            action = "매일 같은 시간에 혈당을 측정해 보세요.",
            iconKey = TipIconKey.REGULAR_MEDICATION
        )

        assertEquals(TipIconKey.REGULAR_MEDICATION, tip.resolvedIconKey())
    }

    @Test
    fun `이전 저장 리포트는 문구에서 아이콘을 안전하게 보완한다`() {
        val tip = tip(
            domain = ReportDomain.SLEEP_PSYCH,
            action = "잠들기 한 시간 전에는 스마트폰 사용을 줄여 보세요."
        )

        assertEquals(TipIconKey.REDUCE_SMARTPHONE, tip.resolvedIconKey())
    }

    @Test
    fun `전문가별 첫 팁 하나씩 총 세 개를 정해진 순서로 선택한다`() {
        val tips = listOf(
            tip(ReportDomain.NUTRITION, "채소를 곁들여 보세요."),
            tip(ReportDomain.ENDOCRINE, "혈당을 기록해 보세요."),
            tip(ReportDomain.ENDOCRINE, "복약 알람을 설정해 보세요."),
            tip(ReportDomain.SLEEP_PSYCH, "수면 환경을 정돈해 보세요.")
        )

        val selected = tips.onePerSpecialist()

        assertEquals(3, selected.size)
        assertEquals(
            listOf(ReportDomain.ENDOCRINE, ReportDomain.NUTRITION, ReportDomain.SLEEP_PSYCH),
            selected.map { it.domain }
        )
        assertEquals("혈당을 기록해 보세요.", selected.first().action)
    }

    @Test
    fun `iconKey가 없는 이전 JSON도 읽을 수 있다`() {
        val json = """
            {
              "action": "식사 기록을 유지해 보세요.",
              "reason": "식사와 혈당의 관계를 확인하는 데 도움이 됩니다.",
              "deepLink": "MEAL_RECORD",
              "domain": "NUTRITION"
            }
        """.trimIndent()

        val tip = Json.decodeFromString<ImprovementTip>(json)

        assertNull(tip.iconKey)
        assertEquals(TipIconKey.BALANCED_MEAL, tip.resolvedIconKey())
    }

    @Test
    fun `이전 영양 팁은 혈당 문구가 있어도 식사 아이콘을 우선한다`() {
        val tip = tip(
            domain = ReportDomain.NUTRITION,
            action = "식사 시각과 식후 혈당을 함께 기록해 보세요."
        )

        assertEquals(TipIconKey.BALANCED_MEAL, tip.resolvedIconKey())
    }

    @Test
    fun `이전 수면 팁은 혈당 문구가 있어도 수면 아이콘을 우선한다`() {
        val tip = tip(
            domain = ReportDomain.SLEEP_PSYCH,
            action = "수면 시간과 다음 날 혈당을 확인해 보세요."
        )

        assertEquals(TipIconKey.SLEEP_ENVIRONMENT, tip.resolvedIconKey())
    }

    @Test
    fun `세 전문가의 선택 아이콘이 겹치면 영역별 대체 아이콘으로 분리한다`() {
        val tips = listOf(
            tip(ReportDomain.ENDOCRINE, "혈당 확인", TipIconKey.GLUCOSE_CHECK),
            tip(ReportDomain.NUTRITION, "식사 확인", TipIconKey.GLUCOSE_CHECK),
            tip(ReportDomain.SLEEP_PSYCH, "수면 확인", TipIconKey.GLUCOSE_CHECK)
        )

        val selected = tips.withDistinctResolvedIcons()

        assertEquals(3, selected.mapNotNull { it.iconKey }.distinct().size)
        assertEquals(TipIconKey.GLUCOSE_CHECK, selected[0].iconKey)
        assertEquals(TipIconKey.BALANCED_MEAL, selected[1].iconKey)
        assertEquals(TipIconKey.SLEEP_ENVIRONMENT, selected[2].iconKey)
    }

    @Test
    fun `이전 수면 리포트도 구체적인 행동 제목에 맞는 여러 아이콘을 선택한다`() {
        val cases = listOf(
            "취침 전 스마트폰 줄이기" to TipIconKey.REDUCE_SMARTPHONE,
            "잠들기 전 명상하기" to TipIconKey.MEDITATION,
            "오늘의 감정 일기 쓰기" to TipIconKey.JOURNALING,
            "취침 전 스트레칭하기" to TipIconKey.STRETCHING,
            "저녁에 가볍게 걷기" to TipIconKey.LIGHT_WALK,
            "침실 수면 환경 정돈하기" to TipIconKey.SLEEP_ENVIRONMENT
        )

        cases.forEach { (action, expected) ->
            val tip = ImprovementTip(
                action = action,
                reason = "규칙적인 수면과 생활 리듬 유지에 도움이 됩니다.",
                deepLink = null,
                domain = ReportDomain.SLEEP_PSYCH
            )
            assertEquals(action, expected, tip.resolvedIconKey())
        }
    }

    @Test
    fun `명시된 열두 아이콘 키는 모두 변경 없이 보존한다`() {
        TipIconKey.entries.forEach { iconKey ->
            val tip = tip(
                domain = ReportDomain.ENDOCRINE,
                action = "아이콘 선택 확인",
                iconKey = iconKey
            )
            assertEquals(iconKey.name, iconKey, tip.resolvedIconKey())
        }
    }

    private fun tip(
        domain: ReportDomain,
        action: String,
        iconKey: TipIconKey? = null
    ) = ImprovementTip(
        action = action,
        reason = "테스트 근거",
        deepLink = null,
        domain = domain,
        iconKey = iconKey
    )
}
