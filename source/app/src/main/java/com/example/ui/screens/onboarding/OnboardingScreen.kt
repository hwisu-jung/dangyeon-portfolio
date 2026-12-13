package com.example.ui.screens.onboarding

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.YakSokApplication
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.example.ui.theme.*
import com.example.ui.screens.settings.MedicalSafetyGuideSheet
import com.example.ui.screens.report.withFlexibleKoreanLineBreaks

class OnboardingViewModel(private val application: YakSokApplication) : ViewModel() {
    private val accountContainer = application.container

    companion object {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete_v2")
        
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as YakSokApplication)
                OnboardingViewModel(application)
            }
        }
    }

    val isOnboardingComplete = accountContainer.dataStore.data.map { preferences ->
        preferences[ONBOARDING_COMPLETE] ?: false
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            accountContainer.dataStore.edit { preferences ->
                preferences[ONBOARDING_COMPLETE] = true
            }
        }
    }
}

val Slate300 = Color(0xFFCBD5E1)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onOnboardingComplete: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory)
) {
    val pagerState = rememberPagerState(pageCount = { 4 })
    val coroutineScope = rememberCoroutineScope()
    var showMedicalSafetySheet by remember { mutableStateOf(false) }

    Scaffold(containerColor = Slate50) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f)
            ) { page ->
                when (page) {
                    0 -> Step0Welcome()
                    1 -> Step1Record()
                    2 -> Step2Track()
                    3 -> Step4Report()
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    repeat(pagerState.pageCount) { iteration ->
                        val color = if (pagerState.currentPage == iteration) AppleBlue else Slate300
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(if (pagerState.currentPage == iteration) 24.dp else 6.dp)
                                .background(color, RoundedCornerShape(3.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = { 
                        if (pagerState.currentPage < 3) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        } else {
                            viewModel.completeOnboarding()
                            onOnboardingComplete()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleBlue, disabledContainerColor = Slate300),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = if (pagerState.currentPage == 3) "건강 기록 시작하기" else "다음", 
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "의료 안전 안내",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Slate500,
                    modifier = Modifier
                        .clickable { showMedicalSafetySheet = true }
                        .padding(horizontal = 8.dp)
                )
            }
        }

        if (showMedicalSafetySheet) {
            MedicalSafetyGuideSheet(onDismiss = { showMedicalSafetySheet = false })
        }
    }
}

@Composable
fun Step0Welcome() {
    val infiniteTransition = rememberInfiniteTransition()
    val floatY by infiniteTransition.animateFloat(
        initialValue = -15f,
        targetValue = 15f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.offset(y = floatY.dp)) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.img_dang_coach_doctor),
                    contentDescription = null,
                    modifier = Modifier.size(220.dp)
                )
            }
        }
        
        Column(
            modifier = Modifier.padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "당신을 위한\n건강한 습관",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                color = Slate900,
                textAlign = TextAlign.Center,
                lineHeight = 44.sp,
                letterSpacing = (-1).sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "당연과 함께 매일의 기록을\n간편하고 트렌디하게 관리하세요.",
                style = MaterialTheme.typography.bodyLarge,
                color = Slate600,
                textAlign = TextAlign.Center,
                lineHeight = 26.sp
            )
        }
    }
}

@Composable
fun StepComponent(
    title: String,
    subtitle: String,
    bottomPadding: Dp = 24.dp,
    visual: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 32.dp, top = 24.dp, end = 32.dp, bottom = bottomPadding),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(modifier = Modifier.height(28.dp))
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Slate900)
            Spacer(modifier = Modifier.height(12.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Slate600, lineHeight = 24.sp)
        }
        
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            visual()
        }
    }
}

@Composable
fun Step1Record() {
    StepComponent(
        title = "건강 기록을\n한 곳에서 관리하세요.",
        subtitle = "복약 현황부터 혈당, 수면 시간, 오늘의 식단과 기분까지 파편화된 건강 정보를 앱 하나에 모아 관리합니다."
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(260.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(16.dp)) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Mockup rows for categories
                CategoryRow("혈당", AppleBlue)
                CategoryRow("식단", AppleTeal)
                CategoryRow("수면", AppleIndigo)
                CategoryRow("운동", Slate500)
            }
        }
    }
}

@Composable
fun CategoryRow(name: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(48.dp).background(Slate50, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp)) {
        Box(modifier = Modifier.size(16.dp).background(color, CircleShape))
        Spacer(modifier = Modifier.width(12.dp))
        Text(name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Slate800, modifier = Modifier.weight(1f))
        Box(modifier = Modifier.width(160.dp).height(8.dp).background(Slate200, RoundedCornerShape(4.dp)))
    }
}

@Composable
fun Step2Track() {
    StepComponent(
        title = "단 몇 번의 터치로\n매일의 상태를 남기세요.",
        subtitle = "번거로운 절차 없이 오늘 먹은 약을 체크하고 혈당 수치를 간편하게 입력하세요."
    ) {
        var checked by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            while(true) {
                delay(1000)
                checked = true
                delay(2000)
                checked = false
                delay(500)
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(260.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(16.dp), contentAlignment = Alignment.Center) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().background(Slate50, RoundedCornerShape(12.dp)).padding(16.dp)
            ) {
                Column {
                    Text("아침 식후 약", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Slate900)
                    Text("메트포르민 외 1건", fontSize = 12.sp, color = Slate500)
                }
                Box(
                    modifier = Modifier.size(32.dp).background(if (checked) AppleGreen else Slate200, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.AnimatedVisibility(visible = checked, enter = scaleIn(), exit = scaleOut()) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun Step4Report() {
    StepComponent(
        title = "누적된 데이터를 바탕으로\n상태를 점검하세요.",
        subtitle = "사용자가 꾸준히 기록한 데이터를 종합하여 건강 목표를 세우고 되돌아볼 수 있도록 리포트를 제공합니다.",
        bottomPadding = 8.dp
    ) {
        val reportShape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = reportShape,
                    spotColor = AppleBlue.copy(alpha = 0.12f)
                )
                .background(Color(0xFFEAF4FF), reportShape)
                .padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.img_dang_coach_doctor),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(0.51f)
                        .fillMaxHeight()
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(0.49f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "식후 평균 혈당 132\nmg/dL로 목표 범위를\n잘 유지하고 계십니다.",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 11.sp,
                        lineHeight = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Slate900,
                        textAlign = TextAlign.Center
                    )
                    Box(
                        modifier = Modifier.size(88.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { 1f },
                            modifier = Modifier.fillMaxSize(),
                            color = Color.White.copy(alpha = 0.9f),
                            strokeWidth = 7.dp,
                            trackColor = Color.Transparent
                        )
                        CircularProgressIndicator(
                            progress = { 0.9f },
                            modifier = Modifier.fillMaxSize(),
                            color = AppleBlue,
                            strokeWidth = 7.dp,
                            trackColor = Color.Transparent
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "나의 건강 점수",
                                color = Slate600,
                                fontSize = 7.5.sp,
                                lineHeight = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "90",
                                    color = Slate900,
                                    fontSize = 24.sp,
                                    lineHeight = 25.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "/100",
                                    modifier = Modifier.padding(start = 1.dp, bottom = 2.dp),
                                    color = Slate700,
                                    fontSize = 8.sp,
                                    lineHeight = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OnboardingReportMetric("평균 공복혈당", "96", "mg/dL", Modifier.weight(1f))
                OnboardingReportMetric("평균 식후혈당", "132", "mg/dL", Modifier.weight(1f))
                OnboardingReportMetric("복약 이행률", "38", "%", Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(7.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .shadow(
                        elevation = 6.dp,
                        shape = RoundedCornerShape(14.dp),
                        spotColor = AppleBlue.copy(alpha = 0.1f)
                    ),
                color = Color.White.copy(alpha = 0.94f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)) {
                    Text(
                        text = "당코치의 조언",
                        color = AppleBlue,
                        fontSize = 12.5.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    OnboardingAdviceRow("식후 평균 혈당은 목표 범위입니다.")
                    OnboardingAdviceRow("수면·스트레스가 안정적으로 기록됐습니다.")
                    OnboardingAdviceRow("식사 기록과 함께 변화를 살펴보세요.")
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OutlinedButton(
                    onClick = {},
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, AppleBlue),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("판단 근거 보기", color = AppleBlue, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = {},
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleBlue),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("맞춤 팁 보기", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun OnboardingAdviceRow(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            modifier = Modifier.size(10.dp),
            tint = AppleBlue
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = Slate700,
            fontSize = 9.5.sp,
            lineHeight = 11.5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingReportMetric(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .shadow(
                elevation = 6.dp,
                shape = RoundedCornerShape(13.dp),
                spotColor = AppleBlue.copy(alpha = 0.1f)
            ),
        color = Color.White,
        shape = RoundedCornerShape(13.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                color = Slate700,
                fontSize = 9.5.sp,
                lineHeight = 11.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    color = Slate900,
                    fontSize = 18.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Black
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = unit,
                    modifier = Modifier.padding(bottom = 1.dp),
                    color = Slate600,
                    fontSize = 7.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
