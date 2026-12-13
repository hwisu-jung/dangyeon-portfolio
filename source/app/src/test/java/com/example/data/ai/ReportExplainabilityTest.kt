package com.example.data.ai

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportExplainabilityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun scoreBreakdown_preservesComponentsWeightsAndRecordCounts() {
        val result = ReportScoreCalculator.calculate(
            ReportScoreInputs(
                glucoseRecordCount = 10,
                withinTargetCount = 5,
                hypoglycemiaCount = 0,
                medicationRecordCount = 4,
                medicationTakenCount = 4,
                sleepHours = listOf(8f),
                stressLevels = listOf(1),
                nutritionRecordCount = 4
            )
        )

        assertEquals(70, result.total)
        assertEquals(100, result.breakdown.availableWeightTotal)
        assertTrue(result.breakdown.missingComponents.isEmpty())
        assertEquals(
            listOf(60, 15, 15, 10),
            result.breakdown.components.map { it.weight }
        )
        assertEquals(
            listOf(10, 4, 2, 4),
            result.breakdown.components.map { it.recordCount }
        )
        assertEquals(ReportDomain.ENDOCRINE, result.urgentDomain)
    }

    @Test
    fun scoreBreakdown_missingRecordsAreExcludedAndDisclosed() {
        val result = ReportScoreCalculator.calculate(
            ReportScoreInputs(
                glucoseRecordCount = 4,
                withinTargetCount = 4,
                hypoglycemiaCount = 0,
                medicationRecordCount = 0,
                medicationTakenCount = 0,
                sleepHours = emptyList(),
                stressLevels = emptyList(),
                nutritionRecordCount = 0
            )
        )

        assertEquals(100, result.total)
        assertEquals(60, result.breakdown.availableWeightTotal)
        assertEquals(
            listOf(
                ReportScoreComponent.MEDICATION,
                ReportScoreComponent.SLEEP_STRESS,
                ReportScoreComponent.NUTRITION
            ),
            result.breakdown.missingComponents
        )
    }

    @Test
    fun evidenceLink_opensTheExactPdfPageAndReplacesOldFragment() {
        val evidence = sampleEvidence(
            sourceUrl = "https://example.org/type2.pdf#page=1",
            sourcePage = 41
        )

        assertEquals(
            "https://example.org/type2.pdf#page=41",
            evidence.pageSpecificSourceUrl()
        )
    }

    @Test
    fun evidenceLink_keepsBlankOrInvalidPageUrlSafe() {
        assertEquals("", sampleEvidence(sourceUrl = "", sourcePage = 41).pageSpecificSourceUrl())
        assertEquals(
            "https://example.org/type2.pdf",
            sampleEvidence(sourceUrl = "https://example.org/type2.pdf", sourcePage = 0)
                .pageSpecificSourceUrl()
        )
    }

    @Test
    fun oldPayload_withoutExplainabilityFieldsStillDecodes() {
        val oldPayload = json.decodeFromString<ReportPayload>(
            """
            {
              "tone": "ENCOURAGE",
              "urgentDomain": null,
              "findings": [],
              "metric1": null,
              "metric2": null,
              "tips": []
            }
            """.trimIndent()
        )

        assertNull(oldPayload.scoreBreakdown)
        assertNull(oldPayload.fallback)
    }

    @Test
    fun fallbackDisclosure_roundTripsWithoutRawFailureDetails() {
        val payload = ReportFallbackDisclosure(
            used = true,
            reasons = listOf(ReportFallbackReason.AGENT_RESPONSE_UNAVAILABLE),
            agentRoles = listOf(ReportAgentRole.NUTRITION),
            message = "일부 AI 응답을 받지 못해 해당 영역에 검증된 안전 문구를 사용했습니다."
        )

        val restored = json.decodeFromString<ReportFallbackDisclosure>(
            json.encodeToString(ReportFallbackDisclosure.serializer(), payload)
        )

        assertTrue(restored.used)
        assertFalse(restored.validationReplacement)
        assertEquals(listOf(ReportAgentRole.NUTRITION), restored.agentRoles)
    }

    @Test
    fun specialistTips_keepsExactlyOneTipPerExpertInProductOrder() {
        val tips = listOf(
            tip(ReportDomain.ENDOCRINE, "내분비 첫 번째"),
            tip(ReportDomain.ENDOCRINE, "내분비 추가"),
            tip(ReportDomain.SLEEP_PSYCH, "심리·수면"),
            tip(ReportDomain.NUTRITION, "영양")
        )

        val result = tips.onePerSpecialist()

        assertEquals(3, result.size)
        assertEquals(
            listOf(ReportDomain.ENDOCRINE, ReportDomain.NUTRITION, ReportDomain.SLEEP_PSYCH),
            result.map { it.domain }
        )
        assertEquals(listOf("내분비 첫 번째", "영양", "심리·수면"), result.map { it.action })
    }

    private fun tip(domain: ReportDomain, action: String) = ImprovementTip(
        action = action,
        reason = "테스트 근거",
        deepLink = null,
        domain = domain
    )

    private fun sampleEvidence(sourceUrl: String, sourcePage: Int) = ReportEvidence(
        key = "FASTING",
        label = "제2형 성인 공복혈당 일반 목표",
        referenceValue = "70–144",
        unit = "mg/dL",
        sourceTitle = "IDF 2025",
        sourcePage = sourcePage,
        sourceUrl = sourceUrl
    )
}
