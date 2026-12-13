package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.GlucoseRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface GlucoseDao {
    @Query("SELECT * FROM glucose_records ORDER BY date DESC, time DESC")
    fun getAllRecords(): Flow<List<GlucoseRecord>>

    @Query("SELECT * FROM glucose_records WHERE date = :date ORDER BY time ASC")
    fun getRecordsForDate(date: String): Flow<List<GlucoseRecord>>

    @Query("SELECT * FROM glucose_records ORDER BY date DESC, time DESC LIMIT :limit")
    fun getRecentRecords(limit: Int): Flow<List<GlucoseRecord>>

    @Query("SELECT * FROM glucose_records WHERE date >= :startDate AND date <= :endDate ORDER BY date ASC")
    fun getRecordsBetweenDates(startDate: String, endDate: String): Flow<List<GlucoseRecord>>

    @Query("SELECT * FROM glucose_records WHERE id = :id")
    suspend fun getRecordById(id: Long): GlucoseRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: GlucoseRecord): Long

    @Update
    suspend fun updateRecord(record: GlucoseRecord)

    @Query("DELETE FROM glucose_records WHERE id = :id")
    suspend fun deleteRecord(id: Long)

    @Query("DELETE FROM glucose_records")
    suspend fun deleteAll()

    @Query("DELETE FROM glucose_records WHERE date >= :startDate AND date <= :endDate")
    suspend fun deleteRecordsBetweenDatesSync(startDate: String, endDate: String)

    @Query("DELETE FROM glucose_records WHERE createdAt = :createdAtMarker")
    suspend fun deleteRecordsByCreatedAtMarker(createdAtMarker: Long): Int
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<GlucoseRecord>)
    @Query("DELETE FROM glucose_records")
    suspend fun clearAll()
}
