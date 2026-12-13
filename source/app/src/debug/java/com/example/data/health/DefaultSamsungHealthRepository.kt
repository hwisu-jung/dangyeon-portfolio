package com.example.data.health

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.local.dao.HealthDailySummaryDao
import com.example.data.local.entity.HealthDailySummary
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.error.AuthorizationException
import com.samsung.android.sdk.health.data.error.ResolvablePlatformException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import com.samsung.android.sdk.health.data.request.LocalDateFilter
import com.samsung.android.sdk.health.data.request.LocalTimeFilter
import java.time.Duration
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow

class DefaultSamsungHealthRepository(
    private val context: Context,
    private val summaryDao: HealthDailySummaryDao
) : SamsungHealthRepository {
    private val exercisePermission = readPermission(DataTypes.EXERCISE)
    private val sleepPermission = readPermission(DataTypes.SLEEP)
    private val stepsPermission = readPermission(DataTypes.STEPS)
    private val activitySummaryPermission = readPermission(DataTypes.ACTIVITY_SUMMARY)
    private val heartRatePermission = readPermission(DataTypes.HEART_RATE)

    private val requiredPermissions = setOf(
        exercisePermission,
        sleepPermission,
        stepsPermission,
        activitySummaryPermission,
        heartRatePermission
    )

    override fun availability(): SamsungHealthAvailability {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return SamsungHealthAvailability.UNAVAILABLE
        }
        val enabled = try {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(SAMSUNG_HEALTH_PACKAGE, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        return if (enabled) SamsungHealthAvailability.AVAILABLE else SamsungHealthAvailability.UNAVAILABLE
    }

    override suspend fun requestPermissions(activity: Activity): Boolean {
        check(availability() == SamsungHealthAvailability.AVAILABLE) {
            "삼성 헬스가 설치되어 있고 사용 가능한 상태인지 확인해 주세요."
        }
        return try {
            val store = store()
            val granted = store.getGrantedPermissions(requiredPermissions)
            val missing = requiredPermissions - granted
            (if (missing.isEmpty()) granted else store.requestPermissions(requiredPermissions, activity)).isNotEmpty()
        } catch (error: ResolvablePlatformException) {
            if (error.hasResolution) {
                error.resolve(activity)
            }
            throw IllegalStateException("삼성 헬스를 업데이트하거나 초기 설정을 마친 뒤 다시 시도해 주세요.", error)
        } catch (error: AuthorizationException) {
            throw IllegalStateException(
                "삼성 헬스 데이터 접근 권한을 확인해 주세요. 개발 중인 앱은 삼성 헬스 개발자 모드가 필요합니다.",
                error
            )
        }
    }

    override suspend fun importSamsungHealth(date: LocalDate): HealthDailySummary = coroutineScope {
        val store = store()
        val granted = store.getGrantedPermissions(requiredPermissions)
        check(granted.any { it in requiredPermissions }) {
            "삼성 헬스 기록 읽기 권한이 필요합니다."
        }

        val start = date.atStartOfDay()
        val end = date.plusDays(1).atStartOfDay()
        val timeFilter = LocalTimeFilter.of(start, end)
        val dateFilter = LocalDateFilter.of(date, date, true, true)

        val exerciseMinutes = async {
            if (exercisePermission !in granted) null else aggregateDurationMinutes(
                store,
                DataType.ExerciseType.TOTAL_DURATION.requestBuilder
                    .setLocalDateFilter(dateFilter)
                    .build()
            )
        }
        val exerciseCount = async {
            if (exercisePermission !in granted) 0 else readPoints(
                store,
                DataTypes.EXERCISE.readDataRequestBuilder
                    .setLocalTimeFilter(timeFilter)
                    .setLimit(MAX_RECORDS)
                    .build()
            ).size
        }
        val sleepMinutes = async {
            if (sleepPermission !in granted) null else aggregateDurationMinutes(
                store,
                DataType.SleepType.TOTAL_DURATION.requestBuilder
                    .setLocalDateFilter(dateFilter)
                    .build()
            )
        }
        val steps = async {
            if (stepsPermission !in granted) null else store.aggregateData(
                DataType.StepsType.TOTAL.requestBuilder
                    .setLocalTimeFilter(timeFilter)
                    .build()
            ).dataList.fold(0L) { total, data -> total + (data.value ?: 0L) }
                .takeIf { it > 0L }
        }
        val calories = async {
            if (activitySummaryPermission !in granted) null else store.aggregateData(
                DataType.ActivitySummaryType.TOTAL_CALORIES_BURNED.requestBuilder
                    .setLocalTimeFilter(timeFilter)
                    .build()
            ).dataList.fold(0.0) { total, data -> total + (data.value?.toDouble() ?: 0.0) }
                .takeIf { it > 0.0 }
        }
        val distance = async {
            if (activitySummaryPermission !in granted) null else store.aggregateData(
                DataType.ActivitySummaryType.TOTAL_DISTANCE.requestBuilder
                    .setLocalTimeFilter(timeFilter)
                    .build()
            ).dataList.fold(0.0) { total, data -> total + (data.value?.toDouble() ?: 0.0) }
                .takeIf { it > 0.0 }
        }
        val heartRatePoints = async {
            if (heartRatePermission !in granted) emptyList() else readPoints(
                store,
                DataTypes.HEART_RATE.readDataRequestBuilder
                    .setLocalTimeFilter(timeFilter)
                    .setLimit(MAX_RECORDS)
                    .build()
            )
        }
        val minHeartRate = async {
            if (heartRatePermission !in granted) null else aggregateFloat(
                store,
                DataType.HeartRateType.MIN.requestBuilder
                    .setLocalDateFilter(dateFilter)
                    .build()
            )?.roundToLong()
        }
        val maxHeartRate = async {
            if (heartRatePermission !in granted) null else aggregateFloat(
                store,
                DataType.HeartRateType.MAX.requestBuilder
                    .setLocalDateFilter(dateFilter)
                    .build()
            )?.roundToLong()
        }

        val heartRates = heartRatePoints.await().flatMap { point ->
            val series = point.getValueOrDefault(
                DataType.HeartRateType.SERIES_DATA,
                emptyList()
            )
            if (series.isNotEmpty()) {
                series.map { it.heartRate.toDouble() }
            } else {
                listOfNotNull(
                    point.getValueOrDefault(DataType.HeartRateType.HEART_RATE, 0f)
                        .takeIf { it > 0f }
                        ?.toDouble()
                )
            }
        }

        val summary = HealthDailySummary(
            date = date.toString(),
            exerciseMinutes = exerciseMinutes.await(),
            exerciseSessionCount = exerciseCount.await(),
            sleepMinutes = sleepMinutes.await(),
            steps = steps.await(),
            caloriesKcal = calories.await(),
            distanceMeters = distance.await(),
            averageHeartRate = heartRates.takeIf { it.isNotEmpty() }
                ?.average()
                ?.roundToLong(),
            minHeartRate = minHeartRate.await(),
            maxHeartRate = maxHeartRate.await()
        )

        if (summary.hasAnyData) {
            summaryDao.upsert(summary)
        } else {
            summaryDao.deleteByDate(summary.date)
        }
        summary
    }

    override fun observeSummary(date: String): Flow<HealthDailySummary?> =
        summaryDao.observeByDate(date)

    private fun store(): HealthDataStore = HealthDataService.getStore(context)

    private suspend fun aggregateDurationMinutes(
        store: HealthDataStore,
        request: com.samsung.android.sdk.health.data.request.AggregateRequest<Duration>
    ): Int? = store.aggregateData(request)
        .dataList
        .fold(Duration.ZERO) { total, data -> total.plus(data.value ?: Duration.ZERO) }
        .toMinutes()
        .takeIf { it > 0L }
        ?.toInt()

    private suspend fun aggregateFloat(
        store: HealthDataStore,
        request: com.samsung.android.sdk.health.data.request.AggregateRequest<Float>
    ): Float? = store.aggregateData(request).dataList.firstOrNull()?.value

    private suspend fun readPoints(
        store: HealthDataStore,
        request: com.samsung.android.sdk.health.data.request.ReadDataRequest<HealthDataPoint>
    ): List<HealthDataPoint> = store.readData(request).dataList

    private companion object {
        const val SAMSUNG_HEALTH_PACKAGE = "com.sec.android.app.shealth"
        const val MAX_RECORDS = 5_000

        fun readPermission(dataType: DataType): Permission = Permission.of(dataType, AccessType.READ)
    }
}
