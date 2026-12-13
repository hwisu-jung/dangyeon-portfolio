package com.example.data.health

import android.app.Activity
import android.content.Context
import com.example.data.local.dao.HealthDailySummaryDao
import com.example.data.local.entity.HealthDailySummary
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * Release builds ship without the Samsung Health SDK (no partner approval for public distribution).
 * Previously imported summaries stay visible; importing is unavailable.
 */
class DefaultSamsungHealthRepository(
    @Suppress("UNUSED_PARAMETER") context: Context,
    private val summaryDao: HealthDailySummaryDao
) : SamsungHealthRepository {
    override fun availability(): SamsungHealthAvailability = SamsungHealthAvailability.UNAVAILABLE

    override suspend fun requestPermissions(activity: Activity): Boolean = false

    override suspend fun importSamsungHealth(date: LocalDate): HealthDailySummary =
        throw IllegalStateException("삼성 헬스 가져오기는 이 빌드에서 사용할 수 없습니다.")

    override fun observeSummary(date: String): Flow<HealthDailySummary?> =
        summaryDao.observeByDate(date)
}
