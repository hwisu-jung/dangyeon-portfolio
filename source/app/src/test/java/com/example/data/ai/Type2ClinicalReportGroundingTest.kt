package com.example.data.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.DefaultClinicalGroundingFacade
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.local.entity.GlucoseRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Type2ClinicalReportGroundingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val catalog = ReferenceCatalogLoader(context).load()
    private val facade = DefaultClinicalGroundingFacade(catalog)

    @Test
    fun type2RecordsUseIdfRulesAndExactSourcePage() {
        val bundle = prepare(
            GlucoseRecord(id = 1, glucoseValue = 145, measurementType = "공복"),
            GlucoseRecord(id = 2, glucoseValue = 100, measurementType = "식전"),
            GlucoseRecord(id = 3, glucoseValue = 145, measurementType = "식후 2시간")
        )

        assertEquals(3, bundle.supportedRecordCount)
        assertEquals(2, bundle.withinTargetCount)
        assertEquals(1, bundle.aboveTargetCount)
        assertEquals(0, bundle.belowTargetCount)
        assertEquals(
            setOf(
                "SMBG_T2_FASTING_GENERAL_TARGET",
                "SMBG_T2_PREMEAL_GENERAL_TARGET",
                "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET",
                "SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET"
            ),
            bundle.allowedEvidenceIds
        )
        bundle.evidence.forEach { evidence ->
            assertEquals("IDF2025-T2-RECOMMENDATIONS", evidence.sourceId)
            assertEquals(41, evidence.sourcePage)
            assertEquals(41, evidence.printedPage)
            assertTrue(evidence.sourceTitle.contains("Type 2 Diabetes"))
            assertTrue(evidence.sourceUrl.contains("IDF_Rec_2025.pdf"))
        }
        assertEquals(
            "제2형 성인 공복혈당 일반 목표",
            bundle.evidence.single { it.key == "SMBG_T2_FASTING_GENERAL_TARGET" }.label
        )
        assertEquals(
            "제2형 성인 식후 2시간 허용 목표",
            bundle.evidence.single { it.key == "SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET" }.label
        )
        val fastingEvidence = bundle.evidence.single { it.key == "SMBG_T2_FASTING_GENERAL_TARGET" }
        assertEquals("International Diabetes Federation", fastingEvidence.sourcePublisher)
        assertEquals(2025, fastingEvidence.publishedYear)
        assertEquals("성인 · 제2형 당뇨병 · 비임신", fastingEvidence.targetPopulation)
        assertEquals("공복 자가혈당", fastingEvidence.measurementContext)
        assertEquals("70 mg/dL 이상, 144 mg/dL 이하를 기준으로 적용", fastingEvidence.applicationRule)
        assertEquals(ReportEvidenceType.TARGET_COMPARISON, fastingEvidence.evidenceType)
        assertEquals("국제당뇨병연맹(IDF) 제2형 당뇨병 진료 권고안", fastingEvidence.sourceDisplayTitle)
        assertEquals(1, fastingEvidence.recordCount)
        assertEquals("145", fastingEvidence.averageValue)
        assertEquals(0, fastingEvidence.withinTargetCount)
        assertEquals(1, fastingEvidence.aboveTargetCount)
        assertEquals(0, fastingEvidence.belowTargetCount)
        assertTrue(fastingEvidence.comparisonSummary.contains("공복 자가혈당 기록 1건의 평균은 145 mg/dL"))
        assertTrue(fastingEvidence.comparisonSummary.contains("높음 1 건"))
        assertTrue(fastingEvidence.individualizationNotice.contains("개별화"))
        assertEquals(35, fastingEvidence.conditionSourcePage)
        assertEquals(35, fastingEvidence.conditionPrintedPage)
        assertTrue(fastingEvidence.conditionSourceSection.orEmpty().contains("Self-monitoring"))
        assertEquals("4–8 mmol/L", fastingEvidence.sourcePublishedValue)
        assertEquals("references/self_monitoring_references.json", fastingEvidence.assetPath)
        assertEquals(
            listOf("IDF2025-2-1-SMBG-T2-FASTING-PREPRANDIAL"),
            fastingEvidence.evidenceIds
        )
        assertTrue(bundle.promptContext.contains("제2형 당뇨병 성인"))
        assertTrue(bundle.promptContext.contains("PDF 41쪽"))
        assertTrue(bundle.allowedNumbers.containsAll(setOf("70", "144", "160")))
        assertFalse(bundle.allowedNumbers.contains("41"))
        assertFalse(bundle.allowedNumbers.contains("2025"))

        val postmealEvidence = bundle.evidence.single {
            it.key == "SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET"
        }
        assertTrue(postmealEvidence.measurementGuidance.contains("식사 시작 후 1-2시간"))
        assertEquals(1, postmealEvidence.withinTargetCount)
        assertEquals(0, postmealEvidence.aboveTargetCount)

        val preferredPostmealEvidence = bundle.evidence.single {
            it.key == "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET"
        }
        assertEquals("70–144", preferredPostmealEvidence.referenceValue)
        assertEquals(0, preferredPostmealEvidence.withinTargetCount)
        assertEquals(1, preferredPostmealEvidence.aboveTargetCount)
        assertEquals("70–160", postmealEvidence.referenceValue)
    }

    @Test
    fun postmealRecordAlwaysIncludesPreferredAndAcceptableEvidence() {
        val bundle = prepare(
            GlucoseRecord(id = 1, glucoseValue = 130, measurementType = "식후 2시간")
        )

        assertEquals(
            setOf(
                "SMBG_T2_POSTMEAL_2H_PREFERRED_TARGET",
                "SMBG_T2_POSTMEAL_2H_ACCEPTABLE_TARGET"
            ),
            bundle.allowedEvidenceIds
        )
        bundle.evidence.forEach { evidence ->
            assertEquals(1, evidence.withinTargetCount)
            assertEquals(0, evidence.aboveTargetCount)
            assertEquals(0, evidence.belowTargetCount)
        }
    }

    @Test
    fun unsupportedMeasurementTimeIsNotGivenAClinicalTarget() {
        val bundle = prepare(
            GlucoseRecord(id = 1, glucoseValue = 120, measurementType = "취침 전"),
            GlucoseRecord(id = 2, glucoseValue = 130, measurementType = "기타")
        )

        assertEquals(0, bundle.supportedRecordCount)
        assertTrue(bundle.evidence.isEmpty())
        assertTrue(bundle.allowedEvidenceIds.isEmpty())
        assertFalse(bundle.promptContext.contains("일반 목표 안"))
    }

    @Test
    fun lowType2RecordIncludesMatchedHypoglycemiaEvidence() {
        val bundle = prepare(
            GlucoseRecord(id = 1, glucoseValue = 60, measurementType = "공복")
        )

        assertEquals(1, bundle.hypoglycemiaCount)
        assertTrue(bundle.allowedEvidenceIds.contains("SMBG_T2_HYPOGLYCEMIA_LEVEL_1"))
        val safety = bundle.evidence.single { it.key == "SMBG_T2_HYPOGLYCEMIA_LEVEL_1" }
        assertEquals(ReportEvidenceType.SAFETY_CHECK, safety.evidenceType)
        assertTrue(safety.comparisonSummary.contains("해당한 기록 1건"))
        assertEquals("KDA2025-FULL-V9", safety.sourceId)
        assertEquals(27, safety.sourcePage)
        assertEquals(53, safety.printedPage)
    }

    private fun prepare(vararg records: GlucoseRecord): Type2GroundingBundle =
        Type2ClinicalReportGrounding.prepare(records.toList(), facade, catalog)
}
