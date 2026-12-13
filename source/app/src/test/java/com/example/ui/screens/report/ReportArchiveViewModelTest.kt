package com.example.ui.screens.report

import com.example.data.local.entity.ReportInsight
import com.example.data.repository.ReportRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReportArchiveViewModelTest {
    @Test fun distinguishesFirstLoadAndSubsequentChanges() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val rows = MutableSharedFlow<List<ReportInsight>>()
            val repo = object : ReportRepository {
                override fun getAllInsights() = rows
                override fun getInsightsForDate(date: String) = rows
                override suspend fun getGenerationCountForDate(date: String, periodDays: Int) = 0
                override suspend fun insertInsight(insight: ReportInsight) = 0L
                override suspend fun deleteInsight(id: Long) {}
            }
            val model = ReportArchiveViewModel(repo)
            assertEquals(ArchiveLoadState.Loading, model.uiState.value)
            runCurrent()
            rows.emit(emptyList()); runCurrent()
            assertEquals(ArchiveLoadState.Loaded(emptyList()), model.uiState.value)
            val report = ReportInsight(id = 1, title = "첫 리포트")
            for (data in listOf(listOf(report), listOf(report.copy(title = "수정")), emptyList())) {
                rows.emit(data); runCurrent()
                assertEquals(ArchiveLoadState.Loaded(data), model.uiState.value)
            }
        } finally { Dispatchers.resetMain() }
    }
}
