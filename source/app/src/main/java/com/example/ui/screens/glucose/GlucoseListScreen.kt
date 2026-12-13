package com.example.ui.screens.glucose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import com.example.data.local.entity.GlucoseRecord
import com.example.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GlucoseListViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                GlucoseListViewModel(application)
            }
        }
    }

    private val repository = application.container.glucoseRepository
    
    private val _records = MutableStateFlow<List<GlucoseRecord>>(emptyList())
    val records: StateFlow<List<GlucoseRecord>> = _records.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getAllRecords().collect { list ->
                _records.value = list
            }
        }
    }

    fun deleteRecord(record: GlucoseRecord) {
        viewModelScope.launch {
            repository.deleteRecord(record.id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlucoseListScreen(
    onNavigateToGlucoseAdd: () -> Unit,
    onNavigateToGlucoseEdit: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    viewModel: GlucoseListViewModel = viewModel(factory = GlucoseListViewModel.Factory)
) {
    val records by viewModel.records.collectAsState()
    var recordToDelete by remember { mutableStateOf<GlucoseRecord?>(null) }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("혈당 기록 목록", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기", tint = Slate900)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToGlucoseAdd,
                containerColor = AppleBlue,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(Icons.Default.Add, contentDescription = "혈당 등록")
            }
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.WaterDrop,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Slate200
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("혈당 기록이 없습니다", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate700)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("하단의 + 버튼을 눌러 추가하세요.", style = MaterialTheme.typography.bodyMedium, color = Slate500, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Text("최근 기록 그래프 (최대 7개)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                    Spacer(modifier = Modifier.height(8.dp))
                    SimpleGlucoseChart(records.take(7).reversed())
                }

                item {
                    Text("전체 기록 목록", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                }

                items(records) { record ->
                    GlucoseRecordCard(
                        record = record,
                        onClick = { onNavigateToGlucoseEdit(record.id) },
                        onDelete = { recordToDelete = record }
                    )
                }
                
                item { Spacer(modifier = Modifier.height(80.dp)) }
            }
        }
    }
    
    if (recordToDelete != null) {
        AlertDialog(
            onDismissRequest = { recordToDelete = null },
            title = { Text("기록 삭제", fontWeight = FontWeight.Bold) },
            text = { Text("정말 이 혈당 기록을 삭제하시겠습니까?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        recordToDelete?.let { viewModel.deleteRecord(it) }
                        recordToDelete = null
                    }
                ) {
                    Text("삭제", color = Color.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { recordToDelete = null }) {
                    Text("취소", color = Slate700)
                }
            },
            containerColor = Color.White
        )
    }
}

@Composable
fun SimpleGlucoseChart(records: List<GlucoseRecord>) {
    if (records.isEmpty()) return
    
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(24.dp), spotColor = Color.Black.copy(alpha = 0.05f), ambientColor = Color.Black.copy(alpha = 0.02f))
            .background(Color.White, RoundedCornerShape(24.dp))
            .padding(16.dp)
    ) {
        val maxGlucose = records.maxOfOrNull { it.glucoseValue }?.coerceAtLeast(150) ?: 150
        val barColor = AppleBlue

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Bottom
        ) {
            records.forEach { record ->
                val fraction = record.glucoseValue.toFloat() / maxGlucose.toFloat()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Text(text = record.glucoseValue.toString(), style = MaterialTheme.typography.labelSmall, color = Slate700, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .fillMaxHeight(fraction)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawRoundRect(
                                color = barColor,
                                size = size,
                                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    // format date to show M.d
                    val parts = record.date.split("-")
                    val shortDate = if (parts.size == 3) "${parts[1]}.${parts[2]}" else record.date
                    Text(text = shortDate, style = MaterialTheme.typography.labelSmall, color = Slate500)
                }
            }
        }
    }
}

@Composable
fun GlucoseRecordCard(
    record: GlucoseRecord,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 8.dp, shape = RoundedCornerShape(16.dp), spotColor = Color.Black.copy(alpha = 0.05f), ambientColor = Color.Black.copy(alpha = 0.02f))
            .background(Color.White, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${record.date} ${record.time}", style = MaterialTheme.typography.labelMedium, color = Slate500, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .background(Emerald100, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(record.measurementType, style = MaterialTheme.typography.labelSmall, color = Emerald700, fontWeight = FontWeight.Bold)
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "삭제", tint = Slate400)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(record.glucoseValue.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Slate900)
                Spacer(modifier = Modifier.width(4.dp))
                Text("mg/dL", style = MaterialTheme.typography.labelMedium, color = Slate400, modifier = Modifier.padding(bottom = 4.dp))
            }
            
            if (record.mealMemo.isNotEmpty() || record.memo.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Slate100))
                Spacer(modifier = Modifier.height(12.dp))
                if (record.mealType.isNotEmpty()) {
                    Text("${record.mealType}: ${record.mealMemo}", style = MaterialTheme.typography.bodySmall, color = Slate700)
                }
                if (record.memo.isNotEmpty()) {
                    Text("메모: ${record.memo}", style = MaterialTheme.typography.bodySmall, color = Slate700)
                }
            }
        }
    }
}
