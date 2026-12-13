package com.example.data.repository

import com.example.data.local.dao.MedicationDao
import com.example.data.local.dao.MedicationLogDao
import com.example.data.local.entity.Medication
import com.example.data.local.entity.MedicationLog
import com.example.data.sync.FirestoreManager
import kotlinx.coroutines.flow.Flow

interface MedicationRepository {
    fun getActiveMedications(): Flow<List<Medication>>
    fun getAllMedications(): Flow<List<Medication>>
    fun getAllLogs(): Flow<List<MedicationLog>>
    suspend fun getMedicationById(id: Long): Medication?
    suspend fun insertMedication(medication: Medication): Long
    suspend fun updateMedication(medication: Medication)
    suspend fun deactivateMedication(id: Long)
    suspend fun deleteMedication(id: Long)
    suspend fun deleteAllMedications()
    
    fun getLogsForDate(date: String): Flow<List<MedicationLog>>
    fun getLogsBetweenDates(startDate: String, endDate: String): Flow<List<MedicationLog>>
    suspend fun insertLog(log: MedicationLog): Long
    suspend fun updateLog(log: MedicationLog)
    suspend fun deleteLog(log: MedicationLog)
    suspend fun deleteFutureLogsForMedication(medicationId: Long, date: String)
    suspend fun deleteAllLogs()
    suspend fun insertAllLogs(logs: List<MedicationLog>)
}

class MedicationRepositoryImpl(
    private val medicationDao: MedicationDao,
    private val logDao: MedicationLogDao,
    private val firestoreManager: FirestoreManager
) : MedicationRepository {
    override fun getActiveMedications() = medicationDao.getActiveMedications()
    override fun getAllMedications() = medicationDao.getAllMedications()
    override fun getAllLogs() = logDao.getAllLogs()
    override suspend fun getMedicationById(id: Long) = medicationDao.getMedicationById(id)
    override suspend fun insertMedication(medication: Medication): Long {
        val id = medicationDao.insertMedication(medication)
        // firestoreManager.saveMedication(medication.copy(id = id))
        return id
    }
    override suspend fun updateMedication(medication: Medication) {
        medicationDao.updateMedication(medication)
        // firestoreManager.saveMedication(medication)
    }
    override suspend fun deactivateMedication(id: Long) {
        medicationDao.deactivateMedication(id)
        val med = medicationDao.getMedicationById(id)
        // med?.let { firestoreManager.saveMedication(it) }
    }
    override suspend fun deleteMedication(id: Long) {
        logDao.deleteAllLogsForMedication(id)
        medicationDao.deleteMedication(id)
        // firestoreManager.deleteMedication(id)
    }
    override suspend fun deleteAllMedications() = medicationDao.deleteAll()

    override fun getLogsForDate(date: String) = logDao.getLogsForDate(date)
    override fun getLogsBetweenDates(startDate: String, endDate: String) = logDao.getLogsBetweenDates(startDate, endDate)
    override suspend fun insertLog(log: MedicationLog): Long {
        val id = logDao.insertLog(log)
        // firestoreManager.saveMedicationLog(log.copy(id = id))
        return id
    }
    override suspend fun updateLog(log: MedicationLog) {
        logDao.updateLog(log)
        // firestoreManager.saveMedicationLog(log)
    }
    override suspend fun deleteLog(log: MedicationLog) {
        logDao.deleteLog(log)
        // firestoreManager.deleteMedicationLog(log.id)
    }
    override suspend fun deleteFutureLogsForMedication(medicationId: Long, date: String) {
        logDao.deleteFutureLogsForMedication(medicationId, date)
    }
    override suspend fun deleteAllLogs() = logDao.deleteAll()
    override suspend fun insertAllLogs(logs: List<MedicationLog>) {
        logs.forEach { insertLog(it) }
    }
}
