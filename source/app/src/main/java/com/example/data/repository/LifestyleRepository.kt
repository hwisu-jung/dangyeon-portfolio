package com.example.data.repository

import com.example.data.local.dao.LifestyleDao
import com.example.data.local.entity.LifestyleRecord
import com.example.data.sync.FirestoreManager
import kotlinx.coroutines.flow.Flow

interface LifestyleRepository {
    fun getAllRecords(): Flow<List<LifestyleRecord>>
    fun getRecordForDate(date: String): Flow<LifestyleRecord?>
    fun getRecentRecords(limit: Int): Flow<List<LifestyleRecord>>
    fun getRecordsBetweenDates(startDate: String, endDate: String): Flow<List<LifestyleRecord>>
    suspend fun insertRecord(record: LifestyleRecord): Long
    suspend fun updateRecord(record: LifestyleRecord)
    suspend fun deleteRecord(id: Long)
    suspend fun deleteAll()
    suspend fun insertAll(records: List<LifestyleRecord>)
}

class LifestyleRepositoryImpl(
    private val dao: LifestyleDao,
    private val firestoreManager: FirestoreManager
) : LifestyleRepository {
    override fun getAllRecords() = dao.getAllRecords()
    override fun getRecordForDate(date: String) = dao.getRecordForDate(date)
    override fun getRecentRecords(limit: Int) = dao.getRecentRecords(limit)
    override fun getRecordsBetweenDates(startDate: String, endDate: String) = dao.getRecordsBetweenDates(startDate, endDate)
    override suspend fun insertRecord(record: LifestyleRecord): Long {
        val id = dao.insertRecord(record)
        // firestoreManager.saveLifestyleRecord(record.copy(id = id))
        return id
    }
    override suspend fun updateRecord(record: LifestyleRecord) {
        dao.updateRecord(record)
        // firestoreManager.saveLifestyleRecord(record)
    }
    override suspend fun deleteRecord(id: Long) {
        dao.deleteRecord(id)
        // firestoreManager.deleteLifestyleRecord(id)
    }
    override suspend fun deleteAll() = dao.deleteAll()
    override suspend fun insertAll(records: List<LifestyleRecord>) {
        records.forEach { insertRecord(it) }
    }
}
