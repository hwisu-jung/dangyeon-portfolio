package com.example.data.health

import android.app.Activity
import com.example.data.local.entity.HealthDailySummary
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

enum class SamsungHealthAvailability {
    AVAILABLE,
    UNAVAILABLE
}

interface SamsungHealthRepository {
    fun availability(): SamsungHealthAvailability

    /** True when at least one required permission is granted. */
    suspend fun requestPermissions(activity: Activity): Boolean
    suspend fun importSamsungHealth(date: LocalDate): HealthDailySummary
    fun observeSummary(date: String): Flow<HealthDailySummary?>
}
