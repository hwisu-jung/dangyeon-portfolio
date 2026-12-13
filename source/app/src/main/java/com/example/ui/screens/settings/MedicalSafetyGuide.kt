package com.example.ui.screens.settings

import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.core.view.WindowCompat
import com.example.YakSokApplication
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Slate900
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val GuideBackground = Color(0xFFF1F5F8)
private const val GUIDE_VERSION = "2026.09.27"

private data class SafetySection(
    val title: String,
    val description: String
)

private val safetySections = listOf(
    SafetySection(
        title = "건강 기록을 정리하는 참고용 서비스예요",
        description = "입력한 혈당, 복약, 식사, 운동·수면 기록을 보기 쉽게 정리합니다. 건강관리 점수와 AI 리포트는 기록에 기반한 참고 정보로, 임상검사나 의료진의 진단이 아닙니다."
    ),
    SafetySection(
        title = "의료진의 진단과 치료를 대신하지 않아요",
        description = "앱 결과만으로 건강 상태를 판단하거나 진료를 미루지 마세요. 건강이 염려되거나 평소와 다른 수치·증상이 나타나면 의사, 약사 등 의료 전문가와 상담하세요."
    ),
    SafetySection(
        title = "약과 치료 계획을 임의로 바꾸지 마세요",
        description = "알림, 점수, 리포트 또는 생활관리 팁만을 근거로 약을 중단하거나 용량·복용시간을 변경하지 마세요. 치료와 복약에 관한 결정은 의료 전문가와 상의해야 합니다."
    )
)

class MedicalSafetyConsentViewModel(private val application: YakSokApplication) : ViewModel() {
    // 의료 안전 안내는 계정 데이터가 아니라 이 기기의 앱 이용 전 확인 단계다.
    // 로그인 전후로 계정별 DataStore가 바뀌어도 중복 표시되지 않도록 기기 공통 저장소를 사용한다.
    private val deviceSettings = com.example.data.auth.AccountStorage.settings(application, null)

    companion object {
        private val MEDICAL_SAFETY_CONSENT =
            booleanPreferencesKey("medical_safety_consent_$GUIDE_VERSION")

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MedicalSafetyConsentViewModel(this[APPLICATION_KEY] as YakSokApplication)
            }
        }
    }

    val isAccepted = deviceSettings.data.map { preferences ->
        preferences[MEDICAL_SAFETY_CONSENT] ?: false
    }

    fun accept() {
        viewModelScope.launch {
            deviceSettings.edit { preferences ->
                preferences[MEDICAL_SAFETY_CONSENT] = true
            }
        }
    }
}

/** 최초 실행 시 반드시 확인하는 전체 화면 의료 안전 동의 단계. */
@Composable
fun MedicalSafetyConsentScreen(onAccept: () -> Unit) {
    BackHandler(enabled = true) { /* 필수 동의 단계에는 이전 앱 화면이 없다. */ }

    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        if (window == null) {
            onDispose { }
        } else {
            val previousNavigationBarColor = window.navigationBarColor
            val insetsController = WindowCompat.getInsetsController(window, view)
            val previousLightNavigationBars = insetsController.isAppearanceLightNavigationBars
            val previousContrastEnforced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced
            } else {
                null
            }

            window.navigationBarColor = android.graphics.Color.WHITE
            insetsController.isAppearanceLightNavigationBars = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }

            onDispose {
                window.navigationBarColor = previousNavigationBarColor
                insetsController.isAppearanceLightNavigationBars = previousLightNavigationBars
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && previousContrastEnforced != null) {
                    window.isNavigationBarContrastEnforced = previousContrastEnforced
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = GuideBackground) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            ConsentHeader()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                SafetyDocument()
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color.White,
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "위 내용을 확인했으며, 건강관리를 위한 참고용 서비스임을 이해했습니다.",
                        color = Slate600,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onAccept,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppleBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = "확인",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.2.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "의료 안전 안내",
                color = Slate900,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "이용 전에 꼭 확인해 주세요",
                color = Slate500,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicalSafetyGuideSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 5.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .background(Slate500, RoundedCornerShape(2.dp))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Text(
                text = "의료 안전 안내",
                color = Slate900,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(Modifier.height(10.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth(),
                color = GuideBackground,
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    safetySections.forEachIndexed { index, section ->
                        Text(
                            text = section.title,
                            color = Slate900,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = section.description,
                            color = Slate600,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )

                        if (index < safetySections.lastIndex) {
                            Spacer(Modifier.height(11.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Slate500.copy(alpha = 0.14f))
                            )
                            Spacer(Modifier.height(11.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppleBlue)
            ) {
                Text("확인", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
        }
    }
}

@Composable
private fun SafetyDocument() {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        safetySections.forEachIndexed { index, section ->
            SafetyInfoCard(section)
            if (index < safetySections.lastIndex) {
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SafetyInfoCard(section: SafetySection) {
    val cardShape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .shadow(
                elevation = 5.dp,
                shape = cardShape,
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        color = Color.White,
        shape = cardShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = section.title,
                color = Slate900,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = section.description,
                color = Slate600,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        }
    }
}
