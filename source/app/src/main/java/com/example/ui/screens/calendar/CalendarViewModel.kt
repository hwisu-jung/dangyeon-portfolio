package com.example.ui.screens.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.*
import com.example.util.DateUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

data class CalendarUiState(
    val selectedDate: String = DateUtils.getCurrentDateString(),
    val isLoading: Boolean = true,
    val logs: List<MedicationLog> = emptyList(),
    val glucoseRecords: List<GlucoseRecord> = emptyList(),
    val lifestyleRecords: List<LifestyleRecord> = emptyList(),
    val reports: List<ReportInsight> = emptyList(),
    val recordedDates: Set<String> = emptySet(),
    val medicationAdherenceByDate: Map<String, Int> = emptyMap()
)

class CalendarViewModel(private val application: YakSokApplication) : ViewModel() {
    private val accountContainer = application.container

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as YakSokApplication)
                CalendarViewModel(application)
            }
        }
    }
    
    private val _uiState = MutableStateFlow(CalendarUiState())
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    init {
        val today = DateUtils.getCurrentDateString()
        selectDate(today)
    }

    fun selectDate(date: String) {
        _uiState.value = _uiState.value.copy(selectedDate = date, isLoading = true)
        loadDataForDate(date)
    }

    fun updateVisibleMonth(year: Int, month: Int) {
        viewModelScope.launch {
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, 1)
            }
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val startDate = format.format(cal.time)
            
            cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            val endDate = format.format(cal.time)
            
            // Generate missing logs up to today for this month
            try {
                val allMeds = accountContainer.medicationRepository.getAllMedications().firstOrNull() ?: emptyList()
                val existingMedLogs = accountContainer.medicationRepository.getLogsBetweenDates(startDate, endDate).firstOrNull() ?: emptyList()
                val existingLogsByDate = existingMedLogs.groupBy { it.scheduledDate }
                
                val todayStr = DateUtils.getCurrentDateString()
                val dateIter = Calendar.getInstance().apply { time = format.parse(startDate)!! }
                val endDbDate = format.parse(endDate)!!.time
                
                while (dateIter.timeInMillis <= endDbDate) {
                    val loopDateStr = format.format(dateIter.time)
                    if (loopDateStr > todayStr) break // Don't generate for future
                    
                    val dayOfWeek = dateIter.get(Calendar.DAY_OF_WEEK).toString()
                    val existingIdsForDay = existingLogsByDate[loopDateStr]?.map { it.medicationId }?.toSet() ?: emptySet()
                    
                    val toInsert = allMeds.filter {
                        it.active && 
                        it.daysOfWeek.split(",").contains(dayOfWeek) && 
                        it.id !in existingIdsForDay 
                    }
                    
                    toInsert.forEach { med ->
                        accountContainer.medicationRepository.insertLog(MedicationLog(
                            medicationId = med.id,
                            medicationName = med.name,
                            scheduledDate = loopDateStr,
                            scheduledTime = String.format(Locale.US, "%02d:%02d", med.hour, med.minute),
                            taken = false
                        ))
                    }
                    dateIter.add(Calendar.DAY_OF_YEAR, 1)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            
            val medLogs = accountContainer.medicationRepository.getLogsBetweenDates(startDate, endDate).firstOrNull() ?: emptyList()
            val gluRecords = accountContainer.glucoseRepository.getRecordsBetweenDates(startDate, endDate).firstOrNull() ?: emptyList()
            val lifeRecords = accountContainer.lifestyleRepository.getRecordsBetweenDates(startDate, endDate).firstOrNull() ?: emptyList()
            val reports = accountContainer.reportRepository.getAllInsights().firstOrNull() ?: emptyList()
            
            val recordDates = mutableSetOf<String>()
            medLogs.forEach { recordDates.add(it.scheduledDate) }
            gluRecords.forEach { recordDates.add(it.date) }
            lifeRecords.forEach { recordDates.add(it.date) }
            reports.forEach { recordDates.add(it.date) }

            val medicationAdherenceByDate = medLogs
                .groupBy { it.scheduledDate }
                .mapValues { (_, logs) ->
                    (logs.count { it.taken } * 100) / logs.size
                }
            
            _uiState.value = _uiState.value.copy(
                recordedDates = recordDates,
                medicationAdherenceByDate = medicationAdherenceByDate
            )
        }
    }

    private fun loadDataForDate(date: String) {
        viewModelScope.launch {
            try {
                val todayStr = DateUtils.getCurrentDateString()
                if (date <= todayStr) {
                    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                    val parsedDate = sdf.parse(date)
                    val calendar = Calendar.getInstance()
                    if (parsedDate != null) calendar.time = parsedDate
                    val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK).toString()
                    
                    val meds = accountContainer.medicationRepository.getAllMedications().firstOrNull() ?: emptyList()
                    val existingLogs = accountContainer.medicationRepository.getLogsForDate(date).firstOrNull() ?: emptyList()
                    val existingIds = existingLogs.map { it.medicationId }.toSet()
                    
                    val toInsert = meds.filter { 
                        it.active && 
                        it.daysOfWeek.split(",").contains(dayOfWeek) && 
                        it.id !in existingIds 
                    }
                    
                    toInsert.forEach { med ->
                        accountContainer.medicationRepository.insertLog(MedicationLog(
                            medicationId = med.id,
                            medicationName = med.name,
                            scheduledDate = date,
                            scheduledTime = String.format(Locale.US, "%02d:%02d", med.hour, med.minute),
                            taken = false
                        ))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            val medLogs = accountContainer.medicationRepository.getLogsForDate(date).firstOrNull() ?: emptyList()
            val gluRecords = accountContainer.glucoseRepository.getRecordsForDate(date).firstOrNull() ?: emptyList()
            val lifeRecord = accountContainer.lifestyleRepository.getRecordForDate(date).firstOrNull()
            val lifeRecords = if (lifeRecord != null) listOf(lifeRecord) else emptyList()
            val reports = accountContainer.reportRepository.getInsightsForDate(date).firstOrNull() ?: emptyList()

            val medicationAdherenceByDate = _uiState.value.medicationAdherenceByDate.toMutableMap().apply {
                if (medLogs.isEmpty()) {
                    remove(date)
                } else {
                    this[date] = (medLogs.count { it.taken } * 100) / medLogs.size
                }
            }

            _uiState.value = _uiState.value.copy(
                isLoading = false,
                logs = medLogs,
                glucoseRecords = gluRecords,
                lifestyleRecords = lifeRecords,
                reports = reports,
                medicationAdherenceByDate = medicationAdherenceByDate
            )
        }
    }

    fun toggleLogTaken(log: MedicationLog) {
        viewModelScope.launch {
            val isNowTaken = !log.taken
            val updatedLog = log.copy(
                taken = isNowTaken,
                takenAt = if (isNowTaken) System.currentTimeMillis() else null
            )
            accountContainer.medicationRepository.updateLog(updatedLog)
            val logs = _uiState.value.logs.toMutableList()
            val index = logs.indexOfFirst { it.id == log.id }
            if (index != -1) {
                logs[index] = updatedLog
                val adherencePercent = (logs.count { it.taken } * 100) / logs.size
                _uiState.value = _uiState.value.copy(
                    logs = logs,
                    medicationAdherenceByDate = _uiState.value.medicationAdherenceByDate +
                        (_uiState.value.selectedDate to adherencePercent)
                )
            }
        }
    }
}
