package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "medications")
data class Medication(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val dosageText: String = "",
    val timing: String = "",
    val hour: Int = 0,
    val minute: Int = 0,
    val memo: String = "",
    val daysOfWeek: String = "1,2,3,4,5,6,7", // 1=Sun, 2=Mon, 3=Tue, 4=Wed, 5=Thu, 6=Fri, 7=Sat
    val alarmType: String = "PUSH", // PUSH, FULL_SCREEN, or NONE
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
