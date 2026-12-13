package com.example.data.repository

import com.example.data.local.dao.ReportInsightDao
import com.example.data.local.entity.ReportInsight
import com.example.data.sync.FirestoreManager
import kotlinx.coroutines.flow.Flow

interface ReportRepository {
    fun getAllInsights(): Flow<List<ReportInsight>>
    fun getInsightsForDate(date: String): Flow<List<ReportInsight>>
    suspend fun getGenerationCountForDate(date: String, periodDays: Int): Int
    suspend fun insertInsight(insight: ReportInsight): Long
    suspend fun deleteInsight(id: Long)
}

class ReportRepositoryImpl(
    private val dao: ReportInsightDao,
    private val firestoreManager: FirestoreManager
) : ReportRepository {
    override fun getAllInsights(): Flow<List<ReportInsight>> = dao.getAllInsights()
    override fun getInsightsForDate(date: String): Flow<List<ReportInsight>> = dao.getInsightsForDate(date)
    override suspend fun getGenerationCountForDate(date: String, periodDays: Int): Int {
        return dao.getGenerationCountForDate(date, periodDays)
    }
    override suspend fun insertInsight(insight: ReportInsight): Long {
        val id = dao.insertInsight(insight)
        android.util.Log.d("ReportRepositoryImpl", "Inserted insight into Room with id: $id")
        // firestoreManager.saveReportInsight(insight.copy(id = id))
        return id
    }
    override suspend fun deleteInsight(id: Long) {
        dao.deleteInsight(id)
        // firestoreManager.deleteReportInsight(id)
    }
}
