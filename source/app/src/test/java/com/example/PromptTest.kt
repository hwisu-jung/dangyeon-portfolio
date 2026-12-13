package com.example

import org.junit.Test

class PromptTest {
    @Test
    fun printPrompt() {
        val fastingGlucoseSize = 7
        val avgFasting = 125
        val over130Fasting = 3
        val postGlucoseSize = 14
        val avgPost = 175
        val over200Post = 2
        val medicationLogsSize = 7
        val takenMeds = 5

        val endocrinePrompt = buildString {
            appendLine("공복혈당 측정 횟수: ${fastingGlucoseSize}회")
            if (avgFasting > 0) appendLine(" - 평균 공복혈당: ${avgFasting} mg/dL (130 초과: ${over130Fasting}회)")
            appendLine("식후/기타 측정 횟수: ${postGlucoseSize}회")
            if (avgPost > 0) appendLine(" - 평균 식후혈당: ${avgPost} mg/dL (200 초과: ${over200Post}회)")
            appendLine("복약 순응도: 총 ${medicationLogsSize}회 중 ${takenMeds}회 복용 완료")
        }.trim()

        val endocrineExample = """관찰: 공복혈당이 평균 185로 목표치를 크게 초과하며 변동성이 큽니다.
근거: 최근 5회 측정 중 4회가 170 이상으로 나타났습니다.
주의: 복약을 지속적으로 누락할 경우 급성 합병증 위험이 있습니다.
제안: 아침 식사 전 혈당을 반드시 확인하고 인슐린 투여를 잊지 마세요."""

        val endocrinePromptFull = """예시입니다.

[입력]
공복혈당 130, 142, 128 / 복약 7일 중 5일 / 체중 72.0kg에서 73.1kg

[출력]
$endocrineExample

이제 아래 데이터로 같은 형식으로 답하세요.

[입력]
$endocrinePrompt

[출력]""".trimIndent()

        println("=== 프롬프트 전문 ===")
        println(endocrinePromptFull)
    }
}
