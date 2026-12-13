package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Survives row deletion so the next sync can send a tombstone. Never store image bytes here. */
@Entity(tableName = "glucose_sync_entries", indices = [Index(value = ["remoteId"], unique = true)])
data class GlucoseSyncEntry(
    @PrimaryKey val localId: Long,
    val remoteId: String,
    val baseJson: String? = null,
    val remoteRevision: Long = 0
)
