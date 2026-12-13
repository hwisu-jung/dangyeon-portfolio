package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "health_daily_summaries")
data class HealthDailySummary(
    @PrimaryKey val date: String,
    val exerciseMinutes: Int? = null,
    val exerciseSessionCount: Int = 0,
    val sleepMinutes: Int? = null,
    val steps: Long? = null,
    val caloriesKcal: Double? = null,
    val distanceMeters: Double? = null,
    val averageHeartRate: Long? = null,
    val minHeartRate: Long? = null,
    val maxHeartRate: Long? = null,
    val importedAt: Long = System.currentTimeMillis(),
    val sourcePackage: String = SAMSUNG_HEALTH_PACKAGE
) {
    val hasAnyData: Boolean
        get() = exerciseMinutes != null ||
            sleepMinutes != null ||
            steps != null ||
            caloriesKcal != null ||
            distanceMeters != null ||
            averageHeartRate != null

    companion object {
        const val SAMSUNG_HEALTH_PACKAGE = "com.sec.android.app.shealth"
    }
}
