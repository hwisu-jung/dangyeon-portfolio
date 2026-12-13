package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "report_insights")
data class ReportInsight(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String = "", // yyyy-MM-dd format
    val periodDays: Int = 0, // 7 or 30
    val type: String = "",
    val title: String = "",
    val summary: String = "",
    val description: String = "",
    val advice: String = "",
    val actionPlan: String = "",
    val score: Int? = null,
    val toneString: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
