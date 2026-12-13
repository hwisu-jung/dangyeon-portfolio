package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "medication_logs",
    indices = [
        Index(
            value = ["medicationId", "scheduledDate", "scheduledTime"],
            unique = true
        )
    ]
)
data class MedicationLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val medicationId: Long = 0,
    val medicationName: String = "",
    val scheduledDate: String = "", // yyyy-MM-dd
    val scheduledTime: String = "", // HH:mm
    val taken: Boolean = false,
    val takenAt: Long? = null,
    val memo: String? = null
)
