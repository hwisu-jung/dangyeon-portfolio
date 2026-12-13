package com.example.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import com.example.util.TestDataGenerator
import androidx.compose.runtime.rememberCoroutineScope


import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.example.ui.screens.report.withFlexibleKoreanLineBreaks

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreTabScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToOnboarding: () -> Unit,
    onNavigateToCustomerSupport: () -> Unit,
    onNavigateToProfile: () -> Unit,
    settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
) {
    val context = LocalContext.current
    val accountContainer = remember { (context.applicationContext as com.example.YakSokApplication).container }
    val ownerUid = accountContainer.ownerUid
    val showLogDialog = remember { mutableStateOf(false) }
    val showTestGeneratorDialog = remember { mutableStateOf(false) }
    val showClearDataDialog = remember { mutableStateOf(false) }
    val showDeleteAllDataDialog = remember { mutableStateOf(false) }
    val showAiModelDialog = remember { mutableStateOf(false) }
    val showMedicalSafetySheet = remember { mutableStateOf(false) }
    val developerModeEnabled by DeveloperModeStore.enabled.collectAsStateWithLifecycle()
    val showDeveloperMenu = com.example.BuildConfig.DEBUG && developerModeEnabled
    var isCreatingPresentationDemo by remember { mutableStateOf(false) }
    var versionTapCount by remember { mutableStateOf(0) }
    var versionTapWindowStart by remember { mutableStateOf(0L) }
    val versionInteractionSource = remember { MutableInteractionSource() }
    val isModelReady by com.example.data.ai.GemmaModelManager.isModelReady.collectAsStateWithLifecycle()
    val downloadProgress by com.example.data.ai.GemmaModelManager.downloadProgress.collectAsStateWithLifecycle()
    val downloadedBytes by com.example.data.ai.GemmaModelManager.downloadedBytes.collectAsStateWithLifecycle()
    val totalBytes by com.example.data.ai.GemmaModelManager.totalBytes.collectAsStateWithLifecycle()
    val contentScrollState = androidx.compose.foundation.rememberScrollState()
    
    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
            ) {
                CenterAlignedTopAppBar(
                    title = { Text("더보기", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Slate900) },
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
                .then(
                    if (showDeveloperMenu || com.example.BuildConfig.DEBUG) {
                        Modifier.verticalScroll(state = contentScrollState)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Top
        ) {
            // Options Section
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 6.dp,
                        shape = RoundedCornerShape(18.dp),
                        spotColor = AppleBlue.copy(alpha = 0.1f)
                    )
                    .background(Color.White, RoundedCornerShape(18.dp))
            ) {
                Column {
                    if (com.example.BuildConfig.DEBUG) {
                    MoreMenuItem(
                        title = "플러스·포인트",
                        subtitle = "Google Play 구매 · 검증 테스트",
                        icon = Icons.Default.CreditCard,
                        iconTint = AppleBlueDark,
                        onClick = { context.startActivity(android.content.Intent().setClassName(
                            context.packageName, "com.example.ui.screens.billing.BillingActivity"
                        )) }
                    )
                    HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "결제 화면 미리보기",
                            subtitle = "플러스·포인트 UI · 실제 결제 없음",
                            icon = Icons.Default.CreditCard,
                            iconTint = AppleBlueDark,
                            onClick = {
                                context.startActivity(android.content.Intent().setClassName(
                                    context.packageName,
                                    "com.example.ui.screens.billing.BillingPreviewActivity"
                                ))
                            }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    MoreMenuItem(
                        title = "프로필 설정",
                        subtitle = "기본 정보 및 당뇨 관리 목표 수정",
                        icon = Icons.Default.Person,
                        iconTint = Slate700,
                        onClick = onNavigateToProfile
                    )
                    HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))

                    MoreMenuItem(
                        title = "설정 및 앱 정보",
                        subtitle = "데이터 관리 및 앱 버전",
                        icon = Icons.Default.Settings,
                        iconTint = Slate700,
                        onClick = onNavigateToSettings
                    )
                    HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                    
                    MoreMenuItem(
                        title = "앱 사용 방법 및 가이드",
                        subtitle = "앱 사용 안내 확인하기",
                        icon = Icons.Default.Info,
                        iconTint = Slate700,
                        onClick = onNavigateToOnboarding
                    )
                    HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))

                    MoreMenuItem(
                        title = "의료 안전 안내",
                        subtitle = "앱 이용 시 주의사항 확인하기",
                        icon = Icons.Default.Description,
                        iconTint = Slate700,
                        onClick = { showMedicalSafetySheet.value = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (showDeveloperMenu) 16.dp else 4.dp))

            if (showDeveloperMenu) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = 6.dp,
                            shape = RoundedCornerShape(18.dp),
                            spotColor = AppleBlue.copy(alpha = 0.1f)
                        )
                        .background(Color.White, RoundedCornerShape(18.dp))
                ) {
                    Column {
                        MoreMenuItem(
                            title = "내장 AI 파일 관리",
                            subtitle = when {
                                isModelReady -> "오프라인 AI 파일 다운로드 완료"
                                downloadProgress != null && (downloadProgress ?: 0f) < 1f -> "오프라인 AI 파일 다운로드 중"
                                else -> "오프라인 AI 파일 다운로드 및 삭제"
                            },
                            icon = Icons.Default.CloudDownload,
                            iconTint = Color(0xFF3B82F6),
                            onClick = { showAiModelDialog.value = true }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "개발자 테스트 로그",
                            subtitle = "앱 크래시 및 에러 로그 확인",
                            icon = Icons.Default.BugReport,
                            iconTint = Color(0xFFEF4444),
                            onClick = { showLogDialog.value = true }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "테스트 데이터 생성",
                            subtitle = "리포트 테스트용 가상 데이터 생성",
                            icon = Icons.Default.Science,
                            iconTint = Color(0xFF8B5CF6),
                            onClick = { showTestGeneratorDialog.value = true }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "시연용 데모 데이터 생성",
                            subtitle = if (isCreatingPresentationDemo) {
                                "30일 통합 건강 기록을 생성하고 있어요"
                            } else {
                                "7일 고득점 · 30일 저득점 통합 시나리오"
                            },
                            icon = Icons.Default.AddChart,
                            iconTint = AppleGreen,
                            onClick = {
                                if (!isCreatingPresentationDemo) {
                                    isCreatingPresentationDemo = true
                                    settingsViewModel.createPresentationDemoData { success ->
                                        isCreatingPresentationDemo = false
                                        Toast.makeText(
                                            context,
                                            if (success) {
                                                "시연용 30일 통합 데이터가 생성되었습니다."
                                            } else {
                                                "시연용 데이터 생성에 실패했습니다."
                                            },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "데이터 초기화",
                            subtitle = "모든 건강 데이터 및 리포트 삭제",
                            icon = Icons.Default.DeleteForever,
                            iconTint = Color(0xFFEF4444),
                            onClick = { showClearDataDialog.value = true }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "데모 데이터 생성",
                            subtitle = "샘플 약, 혈당, 생활습관 기록 생성",
                            icon = Icons.Default.AddChart,
                            iconTint = Color(0xFF3B82F6),
                            onClick = {
                                settingsViewModel.createDemoData {
                                    Toast.makeText(context, "데모 데이터가 생성되었습니다.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "데모 데이터 생성 2",
                            subtitle = "최근 30일간 매일 8개 약물의 변동 복약률 생성",
                            icon = Icons.Default.AddChart,
                            iconTint = Color(0xFFF59E0B),
                            onClick = {
                                settingsViewModel.createVariableAdherenceDemoData { success ->
                                    Toast.makeText(
                                        context,
                                        if (success) "30일 복약률 데모 데이터가 생성되었습니다."
                                        else "데모 데이터 생성에 실패했습니다.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        HorizontalDivider(color = Slate100, modifier = Modifier.padding(horizontal = 16.dp))
                        MoreMenuItem(
                            title = "기기·이전 데이터 삭제",
                            subtitle = "기기 기록과 이전 형식의 서버 기록 삭제",
                            icon = Icons.Default.DeleteSweep,
                            iconTint = Color(0xFFEF4444),
                            onClick = { showDeleteAllDataDialog.value = true }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (!showDeveloperMenu) {
                Spacer(modifier = Modifier.weight(1f))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "버전 ${com.example.BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400,
                    modifier = Modifier
                        .clickable(
                            enabled = com.example.BuildConfig.DEBUG,
                            interactionSource = versionInteractionSource,
                            indication = null
                        ) {
                            if (showDeveloperMenu) {
                                DeveloperModeStore.setEnabled(false)
                                versionTapCount = 0
                                versionTapWindowStart = 0L
                            } else {
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (versionTapWindowStart == 0L || now - versionTapWindowStart > 2_000L) {
                                    versionTapWindowStart = now
                                    versionTapCount = 1
                                } else {
                                    versionTapCount += 1
                                }

                                if (versionTapCount >= 5) {
                                    DeveloperModeStore.setEnabled(true)
                                    versionTapCount = 0
                                    versionTapWindowStart = 0L
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                )
                Text(
                    text = "© 2026 YakSok Team. All rights reserved.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
        }
    }
    

    if (com.example.BuildConfig.DEBUG && showTestGeneratorDialog.value) {
        TestDataGenerationDialog(onDismiss = { showTestGeneratorDialog.value = false })
    }

    if (showMedicalSafetySheet.value) {
        MedicalSafetyGuideSheet(onDismiss = { showMedicalSafetySheet.value = false })
    }

    if (com.example.BuildConfig.DEBUG && showAiModelDialog.value) {
        val isDownloading = downloadProgress != null && (downloadProgress ?: 0f) < 1f
        val progress = downloadProgress ?: 0f
        val downloadedMb = (downloadedBytes ?: 0L) / (1024 * 1024)
        val totalMb = (totalBytes ?: 0L) / (1024 * 1024)
        AlertDialog(
            onDismissRequest = { showAiModelDialog.value = false },
            title = { Text("내장 AI 파일 관리", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = when {
                            isModelReady -> "내장 AI 파일이 휴대폰에 저장되어 있습니다. 필요하면 파일을 삭제하여 저장 공간을 확보할 수 있습니다."
                            isDownloading -> "내장 AI 파일을 다운로드하고 있습니다."
                            else -> "인터넷 없이 AI 기능을 사용하려면 내장 AI 파일을 다운로드해야 합니다. Wi-Fi 연결을 권장합니다."
                        },
                        color = Slate700
                    )
                    if (isDownloading) {
                        Spacer(modifier = Modifier.height(16.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                            color = AppleBlue,
                            trackColor = Slate200
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (totalMb > 0) "$downloadedMb MB / $totalMb MB" else "$downloadedMb MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate500
                        )
                    }
                }
            },
            confirmButton = {
                when {
                    isModelReady -> TextButton(
                        onClick = {
                            com.example.data.ai.GemmaModelManager.deleteAllModels(context)
                            Toast.makeText(context, "내장 AI 파일을 삭제했습니다.", Toast.LENGTH_SHORT).show()
                            showAiModelDialog.value = false
                        }
                    ) { Text("파일 삭제", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold) }
                    isDownloading -> TextButton(onClick = {}, enabled = false) {
                        Text("받는 중...")
                    }
                    else -> TextButton(
                        onClick = {
                            val availableGb = com.example.data.ai.GemmaModelManager.getDeviceSpecs(context).availableStorageGb
                            if (availableGb < 0.6) {
                                Toast.makeText(context, "AI 파일을 받으려면 최소 0.6GB의 여유 공간이 필요합니다.", Toast.LENGTH_LONG).show()
                            } else {
                                com.example.data.ai.GemmaModelManager.startDownload(context)
                            }
                        }
                    ) { Text("받기", color = AppleBlue, fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiModelDialog.value = false }) {
                    Text("닫기", color = Slate600)
                }
            }
        )
    }
    
    if (com.example.BuildConfig.DEBUG && showClearDataDialog.value) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showClearDataDialog.value = false },
            title = { Text("데이터 초기화", fontWeight = FontWeight.Bold) },
            text = { Text("현재 계정의 기기 내 건강 데이터를 삭제하시겠습니까? 먼저 혈당 백업을 꺼야 합니다. 서버 기록은 유지되며 백업을 다시 켜면 복원될 수 있습니다.") },
            confirmButton = {
                val coroutineScope = rememberCoroutineScope()
                androidx.compose.material3.TextButton(
                    onClick = {
                        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                accountContainer.glucoseBackup.clearDeviceData()
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    android.widget.Toast.makeText(context, e.message ?: "초기화하지 못했습니다.", android.widget.Toast.LENGTH_LONG).show()
                                }
                                return@launch
                            }
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                android.widget.Toast.makeText(context, "현재 계정의 데이터가 초기화되었습니다.", android.widget.Toast.LENGTH_SHORT).show()
                                showClearDataDialog.value = false
                            }
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showClearDataDialog.value = false }) {
                    Text("취소", color = Slate500)
                }
            }
        )
    }

    if (com.example.BuildConfig.DEBUG && showDeleteAllDataDialog.value) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDataDialog.value = false },
            title = { Text("기기·이전 데이터 삭제", fontWeight = FontWeight.Bold) },
            text = { Text("현재 계정의 기기 데이터와 이전 형식의 서버 기록을 삭제합니다. 먼저 혈당 백업을 꺼야 합니다. 새 백업 서버의 혈당 기록은 유지되며 백업을 다시 켜면 복원될 수 있습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllDataDialog.value = false
                        settingsViewModel.clearAllData { result ->
                            val message = result.fold(
                                onSuccess = { "기기 데이터와 이전 서버 기록을 삭제했습니다." },
                                onFailure = { it.message ?: "데이터를 삭제하지 못했습니다." }
                            )
                            Toast.makeText(context, message, if (result.isSuccess) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDataDialog.value = false }) {
                    Text("취소", color = Slate500)
                }
            }
        )
    }
    if (com.example.BuildConfig.DEBUG && showLogDialog.value) {
        val prefs = context.getSharedPreferences("crash_logs", android.content.Context.MODE_PRIVATE)
        val logs = prefs.getString("logs", "로그가 없습니다.") ?: "로그가 없습니다."
        val agentLogs by accountContainer.reportManager.debugAgentLogs.collectAsStateWithLifecycle()
        val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
        
        AlertDialog(
            onDismissRequest = { showLogDialog.value = false },
            title = { Text("개발자 테스트 로그") },
            text = {
                Column(modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text("--- 에이전트 동작 원문 ---", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Slate900)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(if (agentLogs.isBlank()) "에이전트 동작 로그가 없습니다." else agentLogs, style = MaterialTheme.typography.bodySmall, color = Slate700)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("--- 시스템 로그 ---", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Slate900)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(logs, style = MaterialTheme.typography.bodySmall, color = Slate700)
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogDialog.value = false }) {
                    Text("닫기")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { 
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val clip = android.content.ClipData.newPlainText("logs", "에이전트 원문:\n$agentLogs\n\n시스템로그:\n$logs")
                        clipboard.setPrimaryClip(clip)
                        Toast.makeText(context, "로그가 복사되었습니다.", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("전체 복사")
                    }
                    TextButton(onClick = { 
                        prefs.edit().remove("logs").apply()
                        accountContainer.reportManager.clearAgentLogs()
                        showLogDialog.value = false
                        Toast.makeText(context, "로그가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                    }) {
                        Text("로그 초기화", color = Color.Red)
                    }
                }
            }
        )
    }
}

@Composable
fun MoreMenuItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp, horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(iconTint.copy(alpha = 0.1f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Slate900, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(subtitle, color = Slate500, style = MaterialTheme.typography.labelMedium)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Slate400)
    }
}

@Composable
fun TestDataGenerationDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val accountContainer = remember { (context.applicationContext as com.example.YakSokApplication).container }
    val coroutineScope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(false) }
    var clearExisting by remember { mutableStateOf(true) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = {
            Text("테스트 데이터 생성", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        },
        text = {
            androidx.compose.foundation.layout.Column {
                Text("어떤 시나리오의 7일치 데이터를 생성할까요?", style = MaterialTheme.typography.bodyMedium, color = Slate700)
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(16.dp))
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(
                        checked = clearExisting,
                        onCheckedChange = { clearExisting = it },
                        enabled = !isLoading
                    )
                    Text("기존 데이터 삭제 후 생성", style = MaterialTheme.typography.bodyMedium)
                }

                androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(16.dp))
                
                if (isLoading) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator()
                    }
                } else {
                    androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Button(
                            onClick = {
                                isLoading = true
                                coroutineScope.launch {
                                    val msg = TestDataGenerator.generateData(context, TestDataGenerator.Scenario.GOOD, clearExisting, accountContainer.ownerUid)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    isLoading = false
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = AppleGreen)
                        ) {
                            Text("양호 시나리오 (80점대)")
                        }
                        
                        androidx.compose.material3.Button(
                            onClick = {
                                isLoading = true
                                coroutineScope.launch {
                                    val msg = TestDataGenerator.generateData(context, TestDataGenerator.Scenario.WARNING, clearExisting, accountContainer.ownerUid)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    isLoading = false
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B))
                        ) {
                            Text("주의 시나리오 (50~60점대)")
                        }
                        
                        androidx.compose.material3.Button(
                            onClick = {
                                isLoading = true
                                coroutineScope.launch {
                                    val msg = TestDataGenerator.generateData(context, TestDataGenerator.Scenario.DANGER, clearExisting, accountContainer.ownerUid)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    isLoading = false
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = AppleRed)
                        ) {
                            Text("위험 시나리오 (30점대)")
                        }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text("닫기", color = Slate500)
            }
        }
    )
}
