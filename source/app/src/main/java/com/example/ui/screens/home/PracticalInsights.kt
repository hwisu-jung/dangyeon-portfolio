package com.example.ui.screens.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PracticalInsightDialog(
    type: QuickInsightType,
    uiState: HomeUiState,
    onDismiss: () -> Unit
) {
    if (type == QuickInsightType.NONE) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            when (type) {
                QuickInsightType.MEDICATION -> PracticalMedicationInsight(uiState)
                QuickInsightType.GLUCOSE -> PracticalGlucoseInsight(uiState)
                QuickInsightType.SLEEP -> PracticalSleepInsight(uiState)
                QuickInsightType.MOOD -> PracticalMoodInsight(uiState)
                else -> {}
            }
        }
    }
}

@Composable
fun PracticalMedicationInsight(uiState: HomeUiState) {
    Text("최근 일주일 복약 기록", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(16.dp))

    // Simple percentage statistic
    val recentLogs = uiState.weeklyMedicationLogs.take(30)
    val total = recentLogs.size
    val taken = recentLogs.count { it.taken }
    val percentage = if (total > 0) (taken.toFloat() / total * 100).toInt() else 0

    Row(verticalAlignment = Alignment.Bottom) {
        Text("$percentage%", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = AppleBlue)
        Spacer(modifier = Modifier.width(8.dp))
        Text("최근 복약 달성률", style = MaterialTheme.typography.bodyLarge, color = Slate600, modifier = Modifier.padding(bottom = 8.dp))
    }

    Spacer(modifier = Modifier.height(16.dp))
    Divider(color = Slate200)
    Spacer(modifier = Modifier.height(16.dp))

    if (recentLogs.isEmpty()) {
        Text("기록이 없습니다.", color = Slate500)
    } else {
        LazyColumn(modifier = Modifier.height(200.dp)) {
            items(recentLogs) { log ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(log.scheduledDate, style = MaterialTheme.typography.bodyMedium, color = Slate800)
                    Text(if (log.taken) "복용 완료" else "미복용", style = MaterialTheme.typography.bodyMedium, color = if (log.taken) AppleGreen else AppleRed, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun PracticalGlucoseInsight(uiState: HomeUiState) {
    Text("최근 혈당 추이", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(16.dp))

    val recentRecords = uiState.weeklyGlucose.take(7).reversed()
    
    if (recentRecords.isEmpty()) {
        Text("최근 기록이 없습니다.", color = Slate500)
    } else {
        val avg = recentRecords.map { it.glucoseValue }.average().toInt()
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$avg", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = AppleTeal)
            Text("mg/dL", style = MaterialTheme.typography.titleMedium, color = Slate500, modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("최근 7회 평균", style = MaterialTheme.typography.bodyLarge, color = Slate600, modifier = Modifier.padding(bottom = 8.dp))
        }

        Spacer(modifier = Modifier.height(24.dp))
        // Bar Chart
        Box(modifier = Modifier.fillMaxWidth().height(150.dp).background(Slate50, RoundedCornerShape(16.dp)).padding(16.dp)) {
            val maxG = recentRecords.maxOf { it.glucoseValue }.coerceAtLeast(150)
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                recentRecords.forEach { record ->
                    val fraction = record.glucoseValue.toFloat() / maxG.toFloat()
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxHeight()) {
                        Text(record.glucoseValue.toString(), style = MaterialTheme.typography.labelSmall, color = Slate700)
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(modifier = Modifier.width(12.dp).fillMaxHeight(fraction)) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRoundRect(color = AppleTeal, size = size, cornerRadius = CornerRadius(4.dp.toPx()))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PracticalSleepInsight(uiState: HomeUiState) {
    Text("최근 수면 시간", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(16.dp))

    val recentRecords = uiState.weeklyLifestyle.filter { it.sleepHours != null }.take(7).reversed()
    if (recentRecords.isEmpty()) {
        Text("기록이 없습니다.", color = Slate500)
    } else {
        val avg = recentRecords.mapNotNull { it.sleepHours }.average().toFloat()
        Row(verticalAlignment = Alignment.Bottom) {
            Text(String.format("%.1f", avg), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = AppleIndigo)
            Text("시간", style = MaterialTheme.typography.titleMedium, color = Slate500, modifier = Modifier.padding(bottom = 8.dp, start = 4.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("평균 수면", style = MaterialTheme.typography.bodyLarge, color = Slate600, modifier = Modifier.padding(bottom = 8.dp))
        }

        Spacer(modifier = Modifier.height(24.dp))
        // Bar Chart
        Box(modifier = Modifier.fillMaxWidth().height(150.dp).background(Slate50, RoundedCornerShape(16.dp)).padding(16.dp)) {
            val maxS = recentRecords.mapNotNull { it.sleepHours }.maxOrNull()?.coerceAtLeast(8f) ?: 8f
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                recentRecords.forEach { record ->
                    val hours = record.sleepHours ?: 0f
                    val fraction = hours / maxS
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom, modifier = Modifier.fillMaxHeight()) {
                        Text(String.format("%.1f", hours), style = MaterialTheme.typography.labelSmall, color = Slate700)
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(modifier = Modifier.width(12.dp).fillMaxHeight(fraction)) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawRoundRect(color = AppleIndigo, size = size, cornerRadius = CornerRadius(4.dp.toPx()))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PracticalMoodInsight(uiState: HomeUiState) {
    Text("최근 기분 변화", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Spacer(modifier = Modifier.height(16.dp))
    
    val recentRecords = uiState.weeklyLifestyle.filter { it.moodLevel != null }.take(7)
    if (recentRecords.isEmpty()) {
        Text("기록이 없습니다.", color = Slate500)
    } else {
        LazyColumn(modifier = Modifier.height(250.dp)) {
            items(recentRecords) { record ->
                val mood = record.moodLevel ?: 3
                val emoji = when(mood) {
                    5 -> "😁 아주 좋음"
                    4 -> "🙂 좋음"
                    3 -> "😐 보통"
                    2 -> "별로"
                    1 -> "우울함"
                    else -> ""
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(record.date, style = MaterialTheme.typography.bodyMedium, color = Slate600)
                    Text(emoji, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate900)
                }
            }
        }
    }
}
