package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "glucose_records")
data class GlucoseRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String = "", // yyyy-MM-dd
    val time: String = "", // HH:mm
    val glucoseValue: Int = 0,
    val measurementType: String = "",
    val mealType: String = "",
    val mealMemo: String = "",
    val mealPhotoBase64: String? = null,
    val medicationTakenRelated: Boolean = false,
    val memo: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
