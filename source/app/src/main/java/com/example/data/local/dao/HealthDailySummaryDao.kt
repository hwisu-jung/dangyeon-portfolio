package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.example.data.local.entity.HealthDailySummary
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDailySummaryDao {
    @Query("SELECT * FROM health_daily_summaries WHERE date = :date")
    fun observeByDate(date: String): Flow<HealthDailySummary?>

    @Upsert
    suspend fun upsert(summary: HealthDailySummary)

    @Query("DELETE FROM health_daily_summaries WHERE date = :date")
    suspend fun deleteByDate(date: String)
}
