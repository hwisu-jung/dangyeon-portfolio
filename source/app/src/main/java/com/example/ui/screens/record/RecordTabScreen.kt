package com.example.ui.screens.record

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordTabScreen(
    onNavigateToGlucoseList: () -> Unit,
    onNavigateToLifestyleList: () -> Unit,
    onNavigateToGlucoseAdd: () -> Unit,
    onNavigateToLifestyleAdd: (String?) -> Unit
) {
    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("기록 관리", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
            }
        },
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RecordCategoryCard(
                title = "아침 기록",
                description = "수면 시간, 피로도, 몸 상태 기록",
                recommendation = "기상 직후 기록 권장",
                icon = Icons.Default.Bedtime,
                iconTint = White,
                iconBgGradient = listOf(AppleIndigo, ApplePurple),
                onViewClick = onNavigateToLifestyleList,
                onAddClick = { onNavigateToLifestyleAdd("MORNING") },
                modifier = Modifier.weight(1f)
            )

            RecordCategoryCard(
                title = "생활 습관 기록",
                description = "물 섭취,운동, 식사 기록",
                recommendation = "식후 및 운동 직후 기록 권장",
                icon = Icons.Default.DirectionsRun,
                iconTint = White,
                iconBgGradient = listOf(AppleTeal, AppleBlue),
                onViewClick = onNavigateToLifestyleList,
                onAddClick = { onNavigateToLifestyleAdd("AFTERNOON") },
                modifier = Modifier.weight(1f)
            )
            
            RecordCategoryCard(
                title = "하루 마무리 기록",
                description = "스트레스, 기분, 자유 메모 기록",
                recommendation = "취침 전 기록 권장",
                icon = Icons.Default.NightsStay,
                iconTint = White,
                iconBgGradient = listOf(Slate800, Slate600),
                onViewClick = onNavigateToLifestyleList,
                onAddClick = { onNavigateToLifestyleAdd("EVENING") },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun RecordCategoryCard(
    title: String,
    description: String,
    recommendation: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBgGradient: List<Color>,
    onViewClick: () -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(18.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            )
            .background(Color.White, RoundedCornerShape(18.dp))
            .clickable(onClick = onAddClick)
            .padding(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            brush = androidx.compose.ui.graphics.Brush.linearGradient(iconBgGradient),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.fillMaxSize())
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = Slate900, fontSize = 22.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(description, style = MaterialTheme.typography.bodyLarge, color = Slate600, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(recommendation, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = iconBgGradient.first(), fontSize = 15.sp)
                }
            }
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onViewClick, modifier = Modifier.height(44.dp)) {
                    Text("목록 보기", color = Slate500, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, fontSize = 16.sp)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onAddClick,
                    colors = ButtonDefaults.buttonColors(containerColor = Slate900, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(48.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "추가", modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("기록하기", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, fontSize = 18.sp)
                }
            }
        }
    }
}
