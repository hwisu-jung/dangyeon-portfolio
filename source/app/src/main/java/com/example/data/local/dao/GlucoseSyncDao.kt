package com.example.data.local.dao

import androidx.room.*
import com.example.data.local.entity.GlucoseSyncEntry

@Dao
interface GlucoseSyncDao {
    @Query("SELECT * FROM glucose_sync_entries")
    suspend fun all(): List<GlucoseSyncEntry>
    @Query("SELECT * FROM glucose_sync_entries WHERE localId = :localId")
    suspend fun find(localId: Long): GlucoseSyncEntry?
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: GlucoseSyncEntry)
    @Update
    suspend fun update(entry: GlucoseSyncEntry)
}
