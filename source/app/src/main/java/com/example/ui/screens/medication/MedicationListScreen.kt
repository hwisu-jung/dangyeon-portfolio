package com.example.ui.screens.medication

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.Medication
import com.example.util.visibleUserMemo
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MedicationListViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                MedicationListViewModel(application)
            }
        }
    }

    private val repository = application.container.medicationRepository
    
    val medications: StateFlow<List<Medication>> = repository.getAllMedications()
        .stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList<Medication>()
        )

    fun toggleActive(medication: Medication) {
        viewModelScope.launch {
            repository.updateMedication(medication.copy(active = !medication.active))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicationListScreen(
    onNavigateToMedicationAdd: () -> Unit,
    onNavigateToMedicationEdit: (Long) -> Unit,
    viewModel: MedicationListViewModel = viewModel(factory = MedicationListViewModel.Factory)
) {
    val medications by viewModel.medications.collectAsState()

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("복약 관리", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToMedicationAdd,
                containerColor = AppleBlue,
                contentColor = Color.White,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "약 등록")
            }
        },
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets.navigationBars
    ) { innerPadding ->
        if (medications.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Medication,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Slate200
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("등록된 약이 없습니다", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate700)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("하단의 + 버튼을 눌러 추가하세요.", style = MaterialTheme.typography.bodyMedium, color = Slate500, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item { Spacer(modifier = Modifier.height(8.dp)) }
                
                items(medications) { medication ->
                    MedicationItemCard(
                        medication = medication,
                        onClick = { onNavigateToMedicationEdit(medication.id) },
                        onToggleActive = { viewModel.toggleActive(medication) }
                    )
                }
                
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
fun MedicationItemCard(
    medication: Medication,
    onClick: () -> Unit,
    onToggleActive: () -> Unit
) {
    val alpha = if (medication.active) 1.0f else 0.5f
    val bg = if (medication.active) Color.White else Slate50
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(16.dp), spotColor = Color.Black.copy(alpha = 0.05f), ambientColor = Color.Black.copy(alpha = 0.02f))
            .background(bg, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = medication.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Slate900.copy(alpha = alpha)
                )
                Switch(
                    checked = medication.active,
                    onCheckedChange = { onToggleActive() },
                    colors = SwitchDefaults.colors(checkedTrackColor = AppleBlue, checkedThumbColor = Color.White)
                )
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            Text("용량/설명: ${medication.dosageText}", style = MaterialTheme.typography.bodyMedium, color = Slate700.copy(alpha = alpha))
            Text("복용 타이밍: ${medication.timing}", style = MaterialTheme.typography.bodyMedium, color = Slate700.copy(alpha = alpha))
            
            val hourStr = medication.hour.toString().padStart(2, '0')
            val minStr = medication.minute.toString().padStart(2, '0')
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("알림 시간: ${hourStr}:${minStr}", style = MaterialTheme.typography.bodyMedium, color = Slate700.copy(alpha = alpha))
                if (medication.active) {
                    Spacer(modifier = Modifier.width(8.dp))
                    var remainingText by remember { mutableStateOf("") }
                    LaunchedEffect(medication.hour, medication.minute) {
                        while (true) {
                            val now = java.util.Calendar.getInstance()
                            val target = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.HOUR_OF_DAY, medication.hour)
                                set(java.util.Calendar.MINUTE, medication.minute)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }
                            if (target.before(now)) {
                                target.add(java.util.Calendar.DAY_OF_YEAR, 1)
                            }
                            val diffMinutes = (target.timeInMillis - now.timeInMillis) / (1000 * 60)
                            val h = diffMinutes / 60
                            val m = diffMinutes % 60
                            remainingText = if (h > 0) "${h}시간 ${m}분 남음" else "${m}분 남음"
                            
                            kotlinx.coroutines.delay(60000L) // limit redraw to per minute
                        }
                    }
                    if (remainingText.isNotEmpty()) {
                        Text(
                            text = remainingText,
                            style = MaterialTheme.typography.labelSmall,
                            color = AppleBlue,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .background(AppleBlue.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            
            medication.memo.visibleUserMemo()?.let { memo ->
                Spacer(modifier = Modifier.height(4.dp))
                Text("메모: $memo", style = MaterialTheme.typography.bodySmall, color = Slate500.copy(alpha = alpha))
            }
        }
    }
}
