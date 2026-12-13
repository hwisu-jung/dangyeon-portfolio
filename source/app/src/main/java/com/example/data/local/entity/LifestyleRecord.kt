package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "lifestyle_records")
data class LifestyleRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String = "", // yyyy-MM-dd
    val exerciseMinutes: Int? = null,
    val sleepHours: Float? = null,
    val waterCups: Int? = null,
    val stressLevel: Int? = null, // 1~5
    val moodLevel: Int? = null, // 1~5
    val fatigueLevel: Int? = null, // 1~5
    val bodyConditionMemo: String = "",
    val mealContent: String = "", // 식사 내용 (추가됨)
    val mealPhotoUri: String = "", // 식사 사진 URI (추가됨)
    val nutritionInfo: String = "", // 영양 정보 (추가됨)
    val freeMemo: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
