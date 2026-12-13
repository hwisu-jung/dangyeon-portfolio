package com.example.ui.screens.lifestyle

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
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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
import com.example.data.local.entity.LifestyleRecord
import com.example.util.visibleUserMemo
import com.example.ui.theme.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LifestyleListViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                LifestyleListViewModel(application)
            }
        }
    }

    private val repository = application.container.lifestyleRepository
    
    private val _records = MutableStateFlow<List<LifestyleRecord>>(emptyList())
    val records: StateFlow<List<LifestyleRecord>> = _records.asStateFlow()

    init {
        viewModelScope.launch {
            repository.getAllRecords().collect { list ->
                _records.value = list
            }
        }
    }

    fun deleteRecord(record: LifestyleRecord) {
        viewModelScope.launch {
            repository.deleteRecord(record.id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifestyleListScreen(
    onNavigateToLifestyleAdd: () -> Unit,
    onNavigateToLifestyleEdit: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    viewModel: LifestyleListViewModel = viewModel(factory = LifestyleListViewModel.Factory)
) {
    val records by viewModel.records.collectAsState()
    var recordToDelete by remember { mutableStateOf<LifestyleRecord?>(null) }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackgroundColor)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("생활습관 기록 목록", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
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
                onClick = onNavigateToLifestyleAdd,
                containerColor = AppleBlue,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(Icons.Default.Add, contentDescription = "생활습관 등록")
            }
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.DirectionsRun,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = Slate200
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("생활습관 기록이 없습니다", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate700)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("하단의 + 버튼을 눌러 추가하세요.", style = MaterialTheme.typography.bodyMedium, color = Slate500, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(records) { record ->
                    LifestyleRecordCard(
                        record = record,
                        onClick = { onNavigateToLifestyleEdit(record.id) },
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
            text = { Text("정말 이 생활습관 기록을 삭제하시겠습니까?") },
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
fun LifestyleRecordCard(
    record: LifestyleRecord,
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
                Text(record.date, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "삭제", tint = Slate400)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("수면: ${record.sleepHours?.let { "${it}시간" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    Text("운동: ${record.exerciseMinutes?.let { "${it}분" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    Text("물 섭취: ${record.waterCups?.let { "${it}컵" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    if (record.mealContent.isNotBlank()) {
                        Text("식사: ${record.mealContent}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    }
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("피로도: ${record.fatigueLevel?.let { "$it/5" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    Text("스트레스: ${record.stressLevel?.let { "$it/5" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                    Text("기분: ${record.moodLevel?.let { "$it/5" } ?: "--"}", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                }
            }

            if (record.mealPhotoUri.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                coil.compose.AsyncImage(
                    model = android.net.Uri.parse(record.mealPhotoUri),
                    contentDescription = "식사 사진",
                    modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            }
            
            val visibleFreeMemo = record.freeMemo.visibleUserMemo()
            if (record.bodyConditionMemo.isNotEmpty() || visibleFreeMemo != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Slate100))
                Spacer(modifier = Modifier.height(12.dp))
                if (record.bodyConditionMemo.isNotEmpty()) {
                    Text("몸 상태: ${record.bodyConditionMemo}", style = MaterialTheme.typography.bodySmall, color = Slate500)
                }
                visibleFreeMemo?.let { memo ->
                    Text("메모: $memo", style = MaterialTheme.typography.bodySmall, color = Slate500)
                }
            }
        }
    }
}
