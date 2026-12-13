package com.example.data.ai

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.Medication
import com.example.data.local.entity.ReportInsight
import com.example.data.remote.BackendApiException
import com.example.data.repository.ReportRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackendReportFailureRetentionTest {
    @Test fun aiFailuresPreserveStoredRecordsAndAllowSubsequentManualWrites() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val errors = listOf(
            BackendApiException(401, "INVALID_TOKEN", false, true, "인증 거부"),
            BackendApiException(402, "AI_BUDGET_EXHAUSTED", false, false, "AI 예산 소진"),
            BackendApiException(429, "AI_DAILY_LIMIT_REACHED", false, true, "호출 한도"),
            BackendApiException(504, "AI_TIMEOUT", true, true, "시간 초과"),
            BackendApiException(503, "AI_SERVICE_UNAVAILABLE", false, false, "AI 중단"),
            java.net.SocketTimeoutException("네트워크 시간 초과")
        )
        for (error in errors) {
            val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
            try {
                val original = GlucoseRecord(id = 1, glucoseValue = 104, measurementType = "공복", memo = "기존 수기 기록")
                db.glucoseDao().insertRecord(original)
                db.medicationDao().insertMedication(Medication(id = 1, name = "기존 약"))
                db.lifestyleDao().insertRecord(LifestyleRecord(id = 1, freeMemo = "기존 생활 기록"))
                val savedReport = ReportInsight(id = 1, title = "기존 리포트")
                db.reportInsightDao().insertInsight(savedReport)
                val dao = db.reportInsightDao()
                val repository = object : ReportRepository {
                    override fun getAllInsights() = dao.getAllInsights()
                    override fun getInsightsForDate(date: String) = dao.getInsightsForDate(date)
                    override suspend fun getGenerationCountForDate(date: String, periodDays: Int) = dao.getGenerationCountForDate(date, periodDays)
                    override suspend fun insertInsight(insight: ReportInsight) = dao.insertInsight(insight)
                    override suspend fun deleteInsight(id: Long) = dao.deleteInsight(id)
                }
                val session = BackendReportSession(generateRemoteReport = { throw error }, isBackendConfigured = { true })
                assertNull(session.generateReport(context, emptyList(), listOf(original), emptyList(), repository))
                assertEquals(ReportProgress.ERROR, session.generationProgress.value)
                assertEquals(original, db.glucoseDao().getRecordById(1))
                assertEquals(listOf(savedReport), dao.getAllInsights().first())

                // Use the actual Room DAOs while AI remains unavailable.
                db.glucoseDao().insertRecord(original.copy(id = 2, glucoseValue = 110))
                db.medicationDao().insertMedication(Medication(id = 2, name = "수기로 추가한 약"))
                db.lifestyleDao().insertRecord(LifestyleRecord(id = 2, freeMemo = "수기로 추가한 생활 기록"))
                assertEquals(2, db.glucoseDao().getAllRecords().first().size)
                assertEquals(2, db.medicationDao().getAllMedications().first().size)
                assertEquals(2, db.lifestyleDao().getAllRecords().first().size)
                assertEquals(listOf(savedReport), dao.getAllInsights().first())
            } finally {
                db.close()
            }
        }
    }
}
