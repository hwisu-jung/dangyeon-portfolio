package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.LifestyleRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface LifestyleDao {
    @Query("SELECT * FROM lifestyle_records ORDER BY date DESC")
    fun getAllRecords(): Flow<List<LifestyleRecord>>

    @Query("SELECT * FROM lifestyle_records WHERE date = :date")
    fun getRecordForDate(date: String): Flow<LifestyleRecord?>

    @Query("SELECT * FROM lifestyle_records ORDER BY date DESC LIMIT :limit")
    fun getRecentRecords(limit: Int): Flow<List<LifestyleRecord>>

    @Query("SELECT * FROM lifestyle_records WHERE date >= :startDate AND date <= :endDate ORDER BY date ASC")
    fun getRecordsBetweenDates(startDate: String, endDate: String): Flow<List<LifestyleRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: LifestyleRecord): Long

    @Update
    suspend fun updateRecord(record: LifestyleRecord)

    @Query("DELETE FROM lifestyle_records WHERE id = :id")
    suspend fun deleteRecord(id: Long)

    @Query("DELETE FROM lifestyle_records")
    suspend fun deleteAll()

    @Query("DELETE FROM lifestyle_records WHERE date >= :startDate AND date <= :endDate")
    suspend fun deleteRecordsBetweenDatesSync(startDate: String, endDate: String)

    @Query("DELETE FROM lifestyle_records WHERE createdAt = :createdAtMarker")
    suspend fun deleteRecordsByCreatedAtMarker(createdAtMarker: Long): Int
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<LifestyleRecord>)
    @Query("DELETE FROM lifestyle_records")
    suspend fun clearAll()
}
