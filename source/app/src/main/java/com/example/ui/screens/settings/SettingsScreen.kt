package com.example.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.example.util.TestDataGenerator
import kotlinx.coroutines.launch

class SettingsViewModel(private val application: YakSokApplication) : ViewModel() {
    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                SettingsViewModel(application)
            }
        }
    }

    private val accountContainer = application.container
    private val firestoreManager = accountContainer.firestoreManager

    fun createDemoData(onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                TestDataGenerator.generateData(
                    context = application,
                    scenario = TestDataGenerator.Scenario.WARNING,
                    clearExisting = false,
                    ownerUid = accountContainer.ownerUid
                )
                onComplete(true)
            } catch (error: Exception) {
                onComplete(false)
            }
        }
    }

    fun createVariableAdherenceDemoData(onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                TestDataGenerator.generateVariableAdherenceData(application, accountContainer.ownerUid)
                onComplete(true)
            } catch (error: Exception) {
                onComplete(false)
            }
        }
    }

    fun createPresentationDemoData(onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            try {
                TestDataGenerator.generatePresentationDemoData(application, accountContainer.ownerUid)
                onComplete(true)
            } catch (error: Exception) {
                onComplete(false)
            }
        }
    }

    init {
        viewModelScope.launch {
            // Trigger check exists on load
            com.example.data.ai.GemmaModelManager.checkModelExists(application)
        }
    }
    

    fun clearAllData(onComplete: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            try {
                accountContainer.glucoseBackup.clearDeviceData()
                firestoreManager.wipeAllUserSubcollections()
                onComplete(Result.success(Unit))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onComplete(Result.failure(e))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    authViewModel: com.example.ui.screens.auth.AuthViewModel = viewModel()
) {
    val context = LocalContext.current
    var showStorageWarningDialog by remember { mutableStateOf(false) }
    var storageWarningRequiredGb by remember { mutableStateOf(0.0) }
    
    val deviceSpecs = remember { com.example.data.ai.GemmaModelManager.getDeviceSpecs(context) }
    
    val storageUsagePercent = remember(deviceSpecs) {
        if (deviceSpecs.totalStorageGb > 0) {
            ((deviceSpecs.totalStorageGb - deviceSpecs.availableStorageGb) / deviceSpecs.totalStorageGb).toFloat()
        } else 0f
    }
    val settingsScrollState = rememberScrollState()

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("설정 및 앱 정보", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기", tint = Slate900)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Slate100))
            }
        },
        containerColor = BackgroundColor
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(
                    state = settingsScrollState,
                    enabled = settingsScrollState.maxValue > 0
                )
        ) {
            if (storageUsagePercent >= 0.9f) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFFFF3E0))
                        .clickable { 
                            storageWarningRequiredGb = 0.0
                            showStorageWarningDialog = true 
                        }
                        .padding(16.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "경고",
                        tint = Color(0xFFF57C00),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "스마트 정리 권장",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE65100)
                        )
                        Text(
                            text = "기기 저장공간이 90% 이상 찼습니다. 탭하여 캐시 데이터를 정리하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFEF6C00)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "자세히",
                        tint = Color(0xFFF57C00)
                    )
                }
            }

            GlucoseBackupSection()
            PrivacySection()
            SettingsCategory("앱 정보")
            ListItem(
                headlineContent = { Text("앱 버전", color = Slate900, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text("v${com.example.BuildConfig.VERSION_NAME}", color = Slate600) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
            ListItem(
                headlineContent = { Text("알림 설정 안내", color = Slate900, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text("기기 설정 > 애플리케이션 > 당연에서 알림이 허용되어야 복약 알림이 울립니다.", color = Slate600) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
            ListItem(
                headlineContent = { Text("앱 사용 중 전면 알림 허용", color = Slate900, fontWeight = FontWeight.SemiBold) },
                supportingContent = { Text("다른 앱 사용 중에도 복약 알람이 화면 전체로 나타나도록 '다른 앱 위에 표시' 권한을 허용해주세요.", color = Slate600) },
                modifier = Modifier.clickable {
                    if (!android.provider.Settings.canDrawOverlays(context)) {
                        val intent = android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    } else {
                        Toast.makeText(context, "이미 권한이 허용되어 있습니다.", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )

            HorizontalDivider(color = Slate200)

            com.example.ui.screens.auth.GuestAccountLink()
            if (com.example.data.auth.AccountStorage.hasLegacyRecords(context)) {
                Text("이전 버전의 공용 기록은 기기에 보존돼 있습니다. 소유 계정을 확인할 수 없어 현재 계정에는 자동으로 연결하지 않았습니다.",
                    modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }

            ListItem(
                headlineContent = { Text("로그아웃", color = Slate900, fontWeight = FontWeight.SemiBold) },
                modifier = Modifier.clickable { authViewModel.signOut() },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
            )
        }

        if (showStorageWarningDialog) {
            AlertDialog(
                onDismissRequest = { showStorageWarningDialog = false },
                title = { Text("저장 공간 부족", fontWeight = FontWeight.Bold, color = Slate900) },
                text = {
                    val availableGb = String.format("%.1f", deviceSpecs.availableStorageGb)
                    Text(
                        text = if (storageWarningRequiredGb > 0.0) {
                            """AI 모델을 다운로드하려면 최소 ${storageWarningRequiredGb}GB의 여유 공간이 필요합니다.
현재 남은 공간: ${availableGb}GB"""
                        } else {
                            "기기 저장공간이 90% 이상 찼습니다. 앱의 캐시 데이터를 지우거나 휴대폰의 불필요한 파일을 정리해주세요."
                        },
                        color = Slate700
                    )
                },
                confirmButton = {
                    TextButton(onClick = { showStorageWarningDialog = false }) {
                        Text("확인", color = AppleBlue)
                    }
                }
            )
        }

    }
}

@Composable
fun SettingsCategory(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = AppleBlue,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
    )
}
