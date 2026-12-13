package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.MedicationLog
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicationLogDao {
    @Query("SELECT * FROM medication_logs ORDER BY scheduledDate DESC, scheduledTime DESC")
    fun getAllLogs(): Flow<List<MedicationLog>>

    @Query("SELECT * FROM medication_logs WHERE scheduledDate = :date ORDER BY scheduledTime ASC")
    fun getLogsForDate(date: String): Flow<List<MedicationLog>>

    @Query("SELECT * FROM medication_logs WHERE scheduledDate >= :startDate AND scheduledDate <= :endDate ORDER BY scheduledDate ASC, scheduledTime ASC")
    fun getLogsBetweenDates(startDate: String, endDate: String): Flow<List<MedicationLog>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLog(log: MedicationLog): Long

    @Update
    suspend fun updateLog(log: MedicationLog)

    @androidx.room.Delete
    suspend fun deleteLog(log: MedicationLog)

    @Query("DELETE FROM medication_logs WHERE medicationId = :medicationId AND scheduledDate >= :date")
    suspend fun deleteFutureLogsForMedication(medicationId: Long, date: String)

    @Query("DELETE FROM medication_logs WHERE medicationId = :medicationId")
    suspend fun deleteAllLogsForMedication(medicationId: Long)

    @Query("DELETE FROM medication_logs")
    suspend fun deleteAll()

    @Query("DELETE FROM medication_logs WHERE scheduledDate >= :startDate AND scheduledDate <= :endDate")
    suspend fun deleteLogsBetweenDatesSync(startDate: String, endDate: String)

    @Query("DELETE FROM medication_logs WHERE medicationName = :medicationName")
    suspend fun deleteLogsByMedicationName(medicationName: String): Int

    @Query("SELECT * FROM medication_logs WHERE medicationName = :medicationName ORDER BY scheduledDate ASC, scheduledTime ASC, id ASC")
    suspend fun getLogsByMedicationNameSync(medicationName: String): List<MedicationLog>
    
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(logs: List<MedicationLog>)
    @Query("DELETE FROM medication_logs")
    suspend fun clearAll()
}
