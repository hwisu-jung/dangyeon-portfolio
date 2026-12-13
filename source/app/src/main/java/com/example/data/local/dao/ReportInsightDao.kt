package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.local.entity.ReportInsight
import kotlinx.coroutines.flow.Flow

@Dao
interface ReportInsightDao {
    @Query("SELECT * FROM report_insights ORDER BY timestamp DESC")
    fun getAllInsights(): Flow<List<ReportInsight>>

    @Query("SELECT * FROM report_insights WHERE date = :date ORDER BY timestamp DESC")
    fun getInsightsForDate(date: String): Flow<List<ReportInsight>>

    @Query("SELECT COUNT(*) FROM report_insights WHERE date = :date AND periodDays = :periodDays")
    suspend fun getGenerationCountForDate(date: String, periodDays: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInsight(insight: ReportInsight): Long

    @Query("DELETE FROM report_insights WHERE id = :id")
    suspend fun deleteInsight(id: Long)
    
    @Query("DELETE FROM report_insights")
    suspend fun deleteAll()
    @Query("DELETE FROM report_insights")
    suspend fun clearAll()
}
