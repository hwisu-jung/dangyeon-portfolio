package com.example.ui.screens.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.ReportInsight
import com.example.data.repository.ReportRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ArchiveLoadState {
    data object Loading : ArchiveLoadState
    data class Loaded(val insights: List<ReportInsight>) : ArchiveLoadState
}

class ReportArchiveViewModel(repository: ReportRepository) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ReportArchiveViewModel((this[APPLICATION_KEY] as YakSokApplication).container.reportRepository)
            }
        }
    }
    private val _uiState = MutableStateFlow<ArchiveLoadState>(ArchiveLoadState.Loading)
    val uiState = _uiState.asStateFlow()
    init {
        viewModelScope.launch {
            repository.getAllInsights().collect { _uiState.value = ArchiveLoadState.Loaded(it) }
        }
    }
}
