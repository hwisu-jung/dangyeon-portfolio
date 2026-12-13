package com.example.data.repository

import com.example.data.local.dao.GlucoseDao
import com.example.data.local.entity.GlucoseRecord
import com.example.data.sync.FirestoreManager
import kotlinx.coroutines.flow.Flow

interface GlucoseRepository {
    fun getAllRecords(): Flow<List<GlucoseRecord>>
    fun getRecordsForDate(date: String): Flow<List<GlucoseRecord>>
    fun getRecentRecords(limit: Int): Flow<List<GlucoseRecord>>
    fun getRecordsBetweenDates(startDate: String, endDate: String): Flow<List<GlucoseRecord>>
    suspend fun getRecordById(id: Long): GlucoseRecord?
    suspend fun insertRecord(record: GlucoseRecord): Long
    suspend fun updateRecord(record: GlucoseRecord)
    suspend fun deleteRecord(id: Long)
    suspend fun deleteAll()
    suspend fun insertAll(records: List<GlucoseRecord>)
}

class GlucoseRepositoryImpl(
    private val dao: GlucoseDao,
    private val firestoreManager: FirestoreManager,
    private val onChanged: () -> Unit = {}
) : GlucoseRepository {
    override fun getAllRecords() = dao.getAllRecords()
    override fun getRecordsForDate(date: String) = dao.getRecordsForDate(date)
    override fun getRecentRecords(limit: Int) = dao.getRecentRecords(limit)
    override fun getRecordsBetweenDates(startDate: String, endDate: String) = dao.getRecordsBetweenDates(startDate, endDate)
    override suspend fun getRecordById(id: Long) = dao.getRecordById(id)
    override suspend fun insertRecord(record: GlucoseRecord): Long {
        val id = dao.insertRecord(record)
        onChanged()
        // firestoreManager.saveGlucoseRecord(record.copy(id = id))
        return id
    }
    override suspend fun updateRecord(record: GlucoseRecord) {
        dao.updateRecord(record)
        onChanged()
        // firestoreManager.saveGlucoseRecord(record)
    }
    override suspend fun deleteRecord(id: Long) {
        dao.deleteRecord(id)
        onChanged()
        // firestoreManager.deleteGlucoseRecord(id)
    }
    override suspend fun deleteAll() { dao.deleteAll(); onChanged() }
    override suspend fun insertAll(records: List<GlucoseRecord>) {
        records.forEach { insertRecord(it) }
    }
}
