package com.example.util

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.Medication
import com.example.data.local.entity.MedicationLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

object TestDataGenerator {
    private val TAG = "TestDataGenerator"
    private val demoDataMutex = Mutex()
    private const val DEMO_MEDICATION_NAME = "시연용 복약"
    private const val DEMO_RECORD_MARKER = "[당연 시연용 기록]"
    private const val DEMO_CREATED_AT_MARKER = -20260908L
    private const val VARIABLE_ADHERENCE_MARKER = "[복약률 시연용 기록 2]"
    private const val PRESENTATION_DEMO_MARKER = "[대회 시연용 통합 기록]"
    private const val PRESENTATION_CREATED_AT_MARKER = -20260913L

    enum class Scenario {
        GOOD, WARNING, DANGER
    }

    suspend fun generateData(context: Context, scenario: Scenario, clearExisting: Boolean, ownerUid: String? = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid): String = demoDataMutex.withLock {
        generateDataLocked(context, scenario, clearExisting, ownerUid)
    }

    suspend fun generateVariableAdherenceData(context: Context, ownerUid: String? = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid): String = demoDataMutex.withLock {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context, ownerUid)
            db.withTransaction {
                val medicationDao = db.medicationDao()
                val medicationLogDao = db.medicationLogDao()
                val medicationNames = (1..8).map { "시연용 복약 2-$it" }

                medicationNames.forEach { medicationLogDao.deleteLogsByMedicationName(it) }
                medicationDao.getAllMedicationsSync()
                    .filter { it.memo == VARIABLE_ADHERENCE_MARKER }
                    .forEach { medication ->
                        medicationLogDao.deleteAllLogsForMedication(medication.id)
                        medicationDao.deleteMedication(medication.id)
                    }

                val medicationIds = medicationNames.mapIndexed { index, name ->
                    medicationDao.insertMedication(
                        Medication(
                            name = name,
                            dosageText = "1정",
                            timing = "지정 시간",
                            hour = 7 + index * 2,
                            minute = 0,
                            alarmType = "NONE",
                            active = false,
                            memo = VARIABLE_ADHERENCE_MARKER
                        )
                    )
                }

                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                val recent30Days = (0 until 30).map { daysAgo ->
                    Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, -daysAgo)
                    }.let { dateFormat.format(it.time) }
                }.reversed()
                val dailyTakenCounts = listOf(
                    8, 5, 2, 7, 4, 1, 6, 3, 8, 0,
                    5, 7, 2, 4, 6, 1, 8, 3, 5, 0,
                    7, 4, 2, 6, 8, 1, 5, 3, 7, 4
                )

                recent30Days.forEachIndexed { dayIndex, date ->
                    val takenCount = dailyTakenCounts[dayIndex]
                    medicationIds.forEachIndexed { medicationIndex, medicationId ->
                        val taken = (medicationIndex + dayIndex) % medicationIds.size < takenCount
                        medicationLogDao.insertLog(
                            MedicationLog(
                                medicationId = medicationId,
                                medicationName = medicationNames[medicationIndex],
                                scheduledDate = date,
                                scheduledTime = String.format(
                                    Locale.US,
                                    "%02d:00",
                                    7 + medicationIndex * 2
                                ),
                                taken = taken,
                                takenAt = if (taken) {
                                    (dateFormat.parse(date)?.time ?: System.currentTimeMillis()) +
                                        (7 + medicationIndex * 2) * 60L * 60L * 1000L
                                } else {
                                    null
                                },
                                memo = VARIABLE_ADHERENCE_MARKER
                            )
                        )
                    }
                }

                "복약률 데모 2 생성 완료 — 최근 30일, 약물 8개, 복약 기록 240건"
            }
        }
    }

    suspend fun generatePresentationDemoData(context: Context, ownerUid: String? = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid): String = demoDataMutex.withLock {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context, ownerUid)
            db.withTransaction {
                val glucoseDao = db.glucoseDao()
                val medicationDao = db.medicationDao()
                val medicationLogDao = db.medicationLogDao()
                val lifestyleDao = db.lifestyleDao()

                // 이전에 만든 시연 데이터만 교체하고 사용자가 직접 입력한 기록은 보존한다.
                glucoseDao.deleteRecordsByCreatedAtMarker(DEMO_CREATED_AT_MARKER)
                glucoseDao.deleteRecordsByCreatedAtMarker(PRESENTATION_CREATED_AT_MARKER)
                lifestyleDao.deleteRecordsByCreatedAtMarker(DEMO_CREATED_AT_MARKER)
                lifestyleDao.deleteRecordsByCreatedAtMarker(PRESENTATION_CREATED_AT_MARKER)
                medicationLogDao.deleteLogsByMedicationName(DEMO_MEDICATION_NAME)

                val replaceableMedicationMarkers = setOf(
                    DEMO_RECORD_MARKER,
                    VARIABLE_ADHERENCE_MARKER,
                    PRESENTATION_DEMO_MARKER
                )
                medicationDao.getAllMedicationsSync()
                    .filter {
                        it.memo in replaceableMedicationMarkers ||
                            it.createdAt == PRESENTATION_CREATED_AT_MARKER
                    }
                    .forEach { medication ->
                        medicationLogDao.deleteAllLogsForMedication(medication.id)
                        medicationDao.deleteMedication(medication.id)
                    }

                val medicationNames = listOf(
                    "시연 복약 1", "시연 복약 2", "시연 복약 3", "시연 복약 4",
                    "시연 복약 5", "시연 복약 6", "시연 복약 7", "시연 복약 8"
                )
                val medicationIds = medicationNames.mapIndexed { index, name ->
                    medicationDao.insertMedication(
                        Medication(
                            name = name,
                            dosageText = "1정",
                            timing = "지정 시간",
                            hour = 7 + index * 2,
                            minute = 0,
                            alarmType = "NONE",
                            active = true,
                            memo = "",
                            createdAt = PRESENTATION_CREATED_AT_MARKER,
                            updatedAt = PRESENTATION_CREATED_AT_MARKER
                        )
                    )
                }

                val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                val dates = (0 until 30).map { daysAgo ->
                    Calendar.getInstance().apply {
                        add(Calendar.DAY_OF_YEAR, -daysAgo)
                    }.let { dateFormat.format(it.time) }
                }.reversed()

                // 오래된 22일은 매우 불규칙하게, 최근 8일은 7일 리포트가
                // 높은 점수가 되도록 87.5~100%의 이행률로 구성한다.
                val dailyTakenCounts = listOf(
                    0, 6, 1, 4, 2, 7, 0, 3, 5, 1, 8,
                    2, 0, 6, 3, 1, 5, 0, 4, 2, 7, 1,
                    8, 7, 8, 8, 7, 8, 7, 8
                )
                val goodFastingValues = listOf(96, 101, 94, 103, 98, 105, 92, 99)
                val goodPostMealValues = listOf(128, 136, 124, 139, 131, 142, 126, 134)
                val poorFastingValues = listOf(168, 181, 154, 193, 176, 201)
                val poorPostMealValues = listOf(218, 246, 205, 271, 232, 258)
                val healthyMeals = listOf(
                    "현미밥과 닭가슴살 샐러드",
                    "잡곡밥과 생선구이",
                    "두부와 채소 반찬",
                    "보리밥과 나물 반찬"
                )
                val irregularMeals = listOf(
                    "라면과 공기밥",
                    "떡볶이와 튀김",
                    "치킨과 탄산음료",
                    "늦은 시간의 볶음밥"
                )

                dates.forEachIndexed { dayIndex, date ->
                    val isRecentGoodPeriod = dayIndex >= dates.size - 8
                    val baseDateMillis = dateFormat.parse(date)?.time ?: System.currentTimeMillis()
                    val fasting = if (isRecentGoodPeriod) {
                        goodFastingValues[dayIndex - (dates.size - 8)]
                    } else {
                        poorFastingValues[dayIndex % poorFastingValues.size]
                    }
                    val firstPostMeal = if (isRecentGoodPeriod) {
                        goodPostMealValues[dayIndex - (dates.size - 8)]
                    } else {
                        poorPostMealValues[dayIndex % poorPostMealValues.size]
                    }
                    val secondPostMeal = if (isRecentGoodPeriod) {
                        (firstPostMeal + if (dayIndex % 2 == 0) 2 else -3).coerceIn(118, 144)
                    } else {
                        poorPostMealValues[(dayIndex + 2) % poorPostMealValues.size]
                    }
                    val meal = if (isRecentGoodPeriod) {
                        healthyMeals[dayIndex % healthyMeals.size]
                    } else {
                        irregularMeals[dayIndex % irregularMeals.size]
                    }

                    listOf(
                        GlucoseRecord(
                            glucoseValue = fasting,
                            measurementType = "공복",
                            date = date,
                            time = "07:10",
                            mealType = "아침",
                            mealMemo = meal,
                            medicationTakenRelated = dailyTakenCounts[dayIndex] > 0,
                            createdAt = PRESENTATION_CREATED_AT_MARKER,
                            updatedAt = PRESENTATION_CREATED_AT_MARKER
                        ),
                        GlucoseRecord(
                            glucoseValue = firstPostMeal,
                            measurementType = "식후 2시간",
                            date = date,
                            time = "10:00",
                            mealType = "아침",
                            mealMemo = meal,
                            medicationTakenRelated = dailyTakenCounts[dayIndex] > 0,
                            createdAt = PRESENTATION_CREATED_AT_MARKER,
                            updatedAt = PRESENTATION_CREATED_AT_MARKER
                        ),
                        GlucoseRecord(
                            glucoseValue = secondPostMeal,
                            measurementType = "식후 2시간",
                            date = date,
                            time = "20:30",
                            mealType = "저녁",
                            mealMemo = meal,
                            medicationTakenRelated = dailyTakenCounts[dayIndex] > 0,
                            createdAt = PRESENTATION_CREATED_AT_MARKER,
                            updatedAt = PRESENTATION_CREATED_AT_MARKER
                        )
                    ).forEach { glucoseDao.insertRecord(it) }

                    lifestyleDao.insertRecord(
                        LifestyleRecord(
                            date = date,
                            exerciseMinutes = if (isRecentGoodPeriod) {
                                35 + (dayIndex % 5) * 5
                            } else {
                                listOf(0, 5, 10, 0, 15)[dayIndex % 5]
                            },
                            sleepHours = if (isRecentGoodPeriod) {
                                listOf(7.2f, 7.6f, 8.0f, 7.8f)[dayIndex % 4]
                            } else {
                                listOf(4.2f, 4.7f, 5.0f, 4.5f)[dayIndex % 4]
                            },
                            waterCups = if (isRecentGoodPeriod) {
                                listOf(7, 8, 9, 8)[dayIndex % 4]
                            } else {
                                listOf(2, 3, 4, 2)[dayIndex % 4]
                            },
                            stressLevel = if (isRecentGoodPeriod) {
                                if (dayIndex % 3 == 0) 2 else 1
                            } else {
                                if (dayIndex % 2 == 0) 5 else 4
                            },
                            moodLevel = if (isRecentGoodPeriod) {
                                if (dayIndex % 3 == 0) 4 else 5
                            } else {
                                if (dayIndex % 2 == 0) 1 else 2
                            },
                            fatigueLevel = if (isRecentGoodPeriod) {
                                if (dayIndex % 3 == 0) 2 else 1
                            } else {
                                if (dayIndex % 2 == 0) 5 else 4
                            },
                            bodyConditionMemo = if (isRecentGoodPeriod) {
                                "수면과 운동 후 컨디션이 안정적이었음"
                            } else {
                                "수면이 부족하고 피로와 스트레스가 높았음"
                            },
                            mealContent = meal,
                            nutritionInfo = if (isRecentGoodPeriod) {
                                "채소와 단백질을 포함한 규칙적인 식사"
                            } else {
                                "탄수화물 비중이 높고 식사 시간이 불규칙함"
                            },
                            freeMemo = "",
                            createdAt = PRESENTATION_CREATED_AT_MARKER,
                            updatedAt = PRESENTATION_CREATED_AT_MARKER
                        )
                    )

                    val takenCount = dailyTakenCounts[dayIndex]
                    medicationIds.forEachIndexed { medicationIndex, medicationId ->
                        val hour = 7 + medicationIndex * 2
                        val taken = (medicationIndex + dayIndex * 3) % medicationIds.size < takenCount
                        medicationLogDao.insertLog(
                            MedicationLog(
                                medicationId = medicationId,
                                medicationName = medicationNames[medicationIndex],
                                scheduledDate = date,
                                scheduledTime = String.format(Locale.US, "%02d:00", hour),
                                taken = taken,
                                takenAt = if (taken) {
                                    baseDateMillis + hour * 60L * 60L * 1000L
                                } else {
                                    null
                                },
                                memo = null
                            )
                        )
                    }
                }

                val resultMessage =
                    "시연용 데이터 생성 완료 — 30일, 혈당 90건, 복약 240건, 생활습관 30건"
                Log.d(TAG, resultMessage)
                resultMessage
            }
        }
    }

    private suspend fun generateDataLocked(context: Context, scenario: Scenario, clearExisting: Boolean, ownerUid: String?): String = withContext(Dispatchers.IO) {
        val db = AppDatabase.getDatabase(context, ownerUid)
        val glucoseDao = db.glucoseDao()
        val medicationDao = db.medicationDao()
        val medicationLogDao = db.medicationLogDao()
        val lifestyleDao = db.lifestyleDao()

        val calendar = Calendar.getInstance()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

        val recent7Days = (0..13).map {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -it)
            dateFormat.format(cal.time)
        }.reversed() // chronological order

        val startDate = recent7Days.first()
        val endDate = recent7Days.last()

        if (clearExisting) {
            glucoseDao.deleteRecordsBetweenDatesSync(startDate, endDate)
            medicationLogDao.deleteLogsBetweenDatesSync(startDate, endDate)
            lifestyleDao.deleteRecordsBetweenDatesSync(startDate, endDate)
        }

        // Demo generation is replaceable and idempotent. Keep user-entered records,
        // but remove the previous demo set before inserting a fresh scenario.
        glucoseDao.deleteRecordsByCreatedAtMarker(DEMO_CREATED_AT_MARKER)
        lifestyleDao.deleteRecordsByCreatedAtMarker(DEMO_CREATED_AT_MARKER)
        medicationLogDao.deleteLogsByMedicationName(DEMO_MEDICATION_NAME)

        // Keep demo logs separate from medications the user may have registered already.
        val demoMedications = medicationDao.getAllMedicationsSync()
            .filter { it.name == DEMO_MEDICATION_NAME }
            .sortedBy { it.id }
        val existingDemoMedication = demoMedications.firstOrNull()
        demoMedications.drop(1).forEach { medicationDao.deleteMedication(it.id) }
        val demoMedication = Medication(
                name = DEMO_MEDICATION_NAME,
                dosageText = "1정",
                timing = "식후 30분",
                hour = 8,
                minute = 0,
                memo = DEMO_RECORD_MARKER,
                createdAt = DEMO_CREATED_AT_MARKER,
                updatedAt = DEMO_CREATED_AT_MARKER
            )
        val medId = existingDemoMedication?.let {
            medicationDao.updateMedication(demoMedication.copy(id = it.id))
            it.id
        } ?: medicationDao.insertMedication(demoMedication)

        var glucoseCount = 0
        var medLogCount = 0
        var lifestyleCount = 0
        var mealCount = 0

        val carbMeals = listOf("김치볶음밥", "잔치국수", "샐러드와 계란", "라면과 공기밥", "치킨과 피자", "떡볶이와 튀김", "야식으로 라면")
        val vegMeals = listOf("현미밥과 나물 반찬", "닭가슴살 샐러드", "된장찌개와 쌈채소", "연어 샐러드", "버섯 볶음과 잡곡밥", "두부 부침과 채소")

        recent7Days.forEachIndexed { index, date ->
            // Glucose
            val fastingGlucoseRange = when (scenario) {
                Scenario.GOOD -> 88..110
                Scenario.WARNING -> 115..135
                Scenario.DANGER -> 140..185
            }
            val postGlucoseRange = when (scenario) {
                Scenario.GOOD -> 120..145
                Scenario.WARNING -> 160..195
                Scenario.DANGER -> 200..260
            }
            
            fun randomTime(baseHour: Int): String {
                val cal = Calendar.getInstance()
                cal.set(Calendar.HOUR_OF_DAY, baseHour)
                cal.set(Calendar.MINUTE, 0)
                cal.add(Calendar.MINUTE, Random.nextInt(-20, 21))
                return SimpleDateFormat("HH:mm", Locale.getDefault()).format(cal.time)
            }

            glucoseDao.insertRecord(
                GlucoseRecord(
                    glucoseValue = fastingGlucoseRange.random(),
                    measurementType = "공복",
                    date = date,
                    time = randomTime(7),
                    createdAt = DEMO_CREATED_AT_MARKER,
                    updatedAt = DEMO_CREATED_AT_MARKER
                )
            )
            glucoseDao.insertRecord(
                GlucoseRecord(
                    glucoseValue = postGlucoseRange.random(),
                    measurementType = "식후 2시간",
                    date = date,
                    time = randomTime(9),
                    createdAt = DEMO_CREATED_AT_MARKER,
                    updatedAt = DEMO_CREATED_AT_MARKER
                )
            ) // 아침 식후
            glucoseDao.insertRecord(
                GlucoseRecord(
                    glucoseValue = postGlucoseRange.random(),
                    measurementType = "식후 2시간",
                    date = date,
                    time = randomTime(20),
                    createdAt = DEMO_CREATED_AT_MARKER,
                    updatedAt = DEMO_CREATED_AT_MARKER
                )
            ) // 저녁 식후
            glucoseCount += 3

            // Lifestyle
            val sleepRange = when (scenario) {
                Scenario.GOOD -> 7.0..8.5
                Scenario.WARNING -> 5.5..6.5
                Scenario.DANGER -> 3.5..5.0
            }
            val moodRange = when (scenario) {
                Scenario.GOOD -> 4..5
                Scenario.WARNING -> 3..3
                Scenario.DANGER -> 1..2
            }
            val stressRange = when (scenario) {
                Scenario.GOOD -> 1..2
                Scenario.WARNING -> 3..3
                Scenario.DANGER -> 4..5
            }
            
            val sleepHours = String.format(Locale.US, "%.1f", sleepRange.start + Random.nextDouble() * (sleepRange.endInclusive - sleepRange.start)).toFloat()
            
            val dailyMealCount = Random.nextInt(2, 4)
            mealCount += dailyMealCount
            val dailyMeals = (1..dailyMealCount).map {
                when (scenario) {
                    Scenario.GOOD -> vegMeals.random()
                    Scenario.WARNING -> if (Random.nextBoolean()) carbMeals.take(3).random() else vegMeals.random()
                    Scenario.DANGER -> carbMeals.takeLast(4).random()
                }
            }
            val mealContent = dailyMeals.joinToString(" / ")

            lifestyleDao.insertRecord(
                LifestyleRecord(
                    date = date,
                    sleepHours = sleepHours,
                    moodLevel = moodRange.random(),
                    stressLevel = stressRange.random(),
                    mealContent = mealContent,
                    freeMemo = DEMO_RECORD_MARKER,
                    createdAt = DEMO_CREATED_AT_MARKER,
                    updatedAt = DEMO_CREATED_AT_MARKER
                )
            )
            lifestyleCount++
        }

        // Medication
        val medDays = when (scenario) {
            Scenario.GOOD -> 7
            Scenario.WARNING -> 5
            Scenario.DANGER -> 3
        }
        val takenDays = recent7Days.shuffled().take(medDays)
        recent7Days.forEach { date ->
            val taken = date in takenDays
            medicationLogDao.insertLog(
                MedicationLog(
                    medicationId = medId,
                    scheduledDate = date,
                    scheduledTime = "08:00",
                    taken = taken,
                    takenAt = if (taken) System.currentTimeMillis() else null,
                    medicationName = DEMO_MEDICATION_NAME,
                    memo = DEMO_RECORD_MARKER
                )
            )
            medLogCount++
        }

        val resultMsg = "[주의] 시나리오 생성 완료 — 혈당 ${glucoseCount}건, 복약 ${medLogCount}건, 생활습관 ${lifestyleCount}건, 식사 ${mealCount}건"
        Log.d(TAG, resultMsg)
        
        // Add to debug logs
        val prefs = context.getSharedPreferences("yaksok_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("logs", "[테스트 데이터] $resultMsg\n" + (prefs.getString("logs", "") ?: "")).apply()
        
        return@withContext resultMsg
    }

    /**
     * Repairs demo rows created by older app versions without touching user data.
     * For each scheduled time, the most complete demo log is retained.
     */
    suspend fun repairDuplicateDemoMedicationData(context: Context, ownerUid: String? = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid): Int = demoDataMutex.withLock {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context, ownerUid)
            db.withTransaction {
                val medicationDao = db.medicationDao()
                val medicationLogDao = db.medicationLogDao()
                val demoMedications = medicationDao.getAllMedicationsSync()
                    .filter { it.name == DEMO_MEDICATION_NAME }
                    .sortedBy { it.id }
                val canonical = demoMedications.firstOrNull() ?: return@withTransaction 0
                val duplicateMedications = demoMedications.drop(1)
                var removedCount = duplicateMedications.size

                val demoLogs = medicationLogDao.getLogsByMedicationNameSync(DEMO_MEDICATION_NAME)
                demoLogs.groupBy { it.scheduledDate to it.scheduledTime }.values.forEach { duplicates ->
                    val retained = duplicates.maxWithOrNull(
                        compareBy<MedicationLog> { it.taken }
                            .thenBy { it.takenAt ?: Long.MIN_VALUE }
                            .thenBy { it.id }
                    ) ?: return@forEach
                    medicationLogDao.updateLog(
                        retained.copy(
                            medicationId = canonical.id,
                            medicationName = DEMO_MEDICATION_NAME,
                            memo = DEMO_RECORD_MARKER
                        )
                    )
                    duplicates.filterNot { it.id == retained.id }.forEach {
                        medicationLogDao.deleteLog(it)
                        removedCount++
                    }
                }

                medicationDao.updateMedication(
                    canonical.copy(
                        dosageText = "1정",
                        timing = "식후 30분",
                        hour = 8,
                        minute = 0,
                        memo = DEMO_RECORD_MARKER,
                        active = true,
                        createdAt = DEMO_CREATED_AT_MARKER,
                        updatedAt = DEMO_CREATED_AT_MARKER
                    )
                )
                duplicateMedications.forEach { medicationDao.deleteMedication(it.id) }
                removedCount
            }
        }
    }

}
