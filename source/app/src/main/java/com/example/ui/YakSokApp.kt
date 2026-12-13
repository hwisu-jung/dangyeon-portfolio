package com.example.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.toRoute
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.InsertChart
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.navigation.*
import com.example.ui.theme.*
import com.example.ui.screens.home.HomeScreen
import com.example.ui.screens.report.ReportScreen
import com.example.ui.screens.settings.MoreTabScreen
import com.example.ui.screens.onboarding.OnboardingScreen
import com.example.ui.screens.medication.MedicationListScreen
import com.example.ui.screens.medication.MedicationAddEditScreen
import com.example.ui.screens.glucose.GlucoseListScreen
import com.example.ui.screens.glucose.GlucoseAddEditScreen
import com.example.ui.screens.lifestyle.LifestyleListScreen
import com.example.ui.screens.lifestyle.LifestyleAddEditScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.CustomerSupportScreen
import com.example.ui.screens.profile.ProfileScreen

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

import com.example.ui.screens.onboarding.OnboardingViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState

import com.example.ui.screens.report.ReportArchiveScreen

import com.example.ui.screens.auth.LoginScreen
import com.example.ui.screens.auth.SignUpScreen
import com.example.ui.screens.auth.AuthViewModel
import com.example.ui.screens.settings.MedicalSafetyConsentScreen
import com.example.ui.screens.settings.MedicalSafetyConsentViewModel

@Composable
fun YakSokApp(
    onboardingViewModel: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory),
    authViewModel: AuthViewModel = viewModel(),
    medicalSafetyViewModel: MedicalSafetyConsentViewModel =
        viewModel(factory = MedicalSafetyConsentViewModel.Factory)
) {
    val isOnboardingComplete by onboardingViewModel.isOnboardingComplete.collectAsState(initial = null)
    val isMedicalSafetyAccepted by medicalSafetyViewModel.isAccepted.collectAsState(initial = null)
    val currentUser by authViewModel.currentUser.collectAsState()
    
    val hasProfile by authViewModel.hasProfile.collectAsState()
    val authError by authViewModel.error.collectAsState()
    
    val context = androidx.compose.ui.platform.LocalContext.current
    val application = context.applicationContext as com.example.YakSokApplication
    var initializationComplete by remember { mutableStateOf(false) }
    var minSplashTimeElapsed by remember {
        mutableStateOf(application.customSplashCompletedForProcess)
    }
    var requiresUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(isOnboardingComplete, currentUser, hasProfile) {
        if (isOnboardingComplete != null && (currentUser == null || (currentUser != null && hasProfile != null))) {
            val app = context.applicationContext as com.example.YakSokApplication
            val minVersion = app.container.firestoreManager.getMinAppVersion()
            if (com.example.BuildConfig.VERSION_CODE < minVersion) {
                requiresUpdate = true
            }
            initializationComplete = true
        }
    }

    LaunchedEffect(Unit) {
        if (!application.customSplashCompletedForProcess) {
            kotlinx.coroutines.delay(1800) // 앱 실행당 한 번만 커스텀 스플래시 노출
            application.customSplashCompletedForProcess = true
        }
        minSplashTimeElapsed = true
    }

    val isReady = initializationComplete && isMedicalSafetyAccepted != null

    val scope = rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                authViewModel.verifyUserStatus()
                scope.launch {
                    val app = context.applicationContext as com.example.YakSokApplication
                    val minVersion = app.container.firestoreManager.getMinAppVersion()
                    if (com.example.BuildConfig.VERSION_CODE < minVersion) {
                        requiresUpdate = true
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    if (currentUser != null && hasProfile == null && authError != null) {
        Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(authError.orEmpty())
                Spacer(Modifier.height(16.dp))
                Button(onClick = authViewModel::retryProfile) { Text("다시 확인") }
                TextButton(onClick = authViewModel::signOut) { Text("로그아웃") }
            }
        }
        return
    }

    if (!minSplashTimeElapsed) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.ic_launcher_mascot_head_2d),
                    contentDescription = null,
                    modifier = Modifier.size(160.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "당연",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Black,
                    color = AppleBlue,
                    letterSpacing = (-2).sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "당뇨 관리 습관을 당연하게",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AppleBlue,
                    letterSpacing = (-0.5).sp
                )
            }
        }
        return
    }

    if (!isReady) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = AppleBlue,
                strokeWidth = 3.dp
            )
        }
        return
    }

    if (requiresUpdate) {
        ForceUpdateScreen()
        return
    }

    if (isMedicalSafetyAccepted != true) {
        MedicalSafetyConsentScreen(onAccept = medicalSafetyViewModel::accept)
        return
    }

    val startDestination: Any = when {
        currentUser == null -> LoginRoute
        hasProfile == false -> SignUpRoute
        isOnboardingComplete != true -> OnboardingRoute
        else -> HomeRoute
    }
    val navController = rememberNavController()

    LaunchedEffect(isOnboardingComplete, currentUser, hasProfile) {
        if (isReady) {
            if (currentUser == null) {
                if (navController.currentBackStackEntry?.destination?.route?.contains("LoginRoute") != true) {
                    navController.navigate(LoginRoute) {
                        popUpTo(navController.graph.id) {
                            inclusive = true
                        }
                        launchSingleTop = true
                    }
                }
            } else if (hasProfile == false) {
                if (navController.currentBackStackEntry?.destination?.route?.contains("SignUpRoute") != true) {
                    navController.navigate(SignUpRoute) {
                        popUpTo(navController.graph.id) {
                            inclusive = true
                        }
                        launchSingleTop = true
                    }
                }
            } else if (isOnboardingComplete != true) {
                if (navController.currentBackStackEntry?.destination?.route?.contains("OnboardingRoute") != true) {
                    navController.navigate(OnboardingRoute) {
                        popUpTo(navController.graph.id) {
                            inclusive = true
                        }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    // Show bottom navigation only on the five top-level tabs.
    val isTopLevel = currentDestination?.route?.let { route ->
        route.contains("HomeRoute") ||
            route.contains("CalendarRoute") ||
            route.contains("RecordTabRoute") ||
            route.contains("ReportRoute") ||
            route.contains("MoreTabRoute")
    } ?: false

    Scaffold(
        containerColor = BackgroundColor,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (isTopLevel) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.White.copy(alpha = 0.98f),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    shadowElevation = 12.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        HorizontalDivider(color = Slate100)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val items = listOf(
                                Triple(HomeRoute, "홈", Icons.Outlined.Home),
                                Triple(CalendarRoute, "캘린더", Icons.Default.CalendarMonth),
                                Triple(RecordTabRoute, "기록", Icons.Outlined.NoteAdd),
                                Triple(ReportRoute, "리포트", Icons.Outlined.InsertChart),
                                Triple(MoreTabRoute, "더보기", Icons.Outlined.MoreHoriz)
                            )
                            items.forEach { (route, label, icon) ->
                                val selected = currentDestination?.hierarchy?.any {
                                    it.route?.contains(route.javaClass.simpleName ?: "") == true
                                } == true
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable(
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            if (!selected) {
                                                navController.navigate(route) {
                                                    popUpTo(navController.graph.id) {
                                                        inclusive = true
                                                    }
                                                    launchSingleTop = true
                                                }
                                            }
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = if (selected) AppleBlue else Slate400,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) AppleBlue else Slate400,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->

        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = innerPadding.calculateTopPadding(),
                        bottom = innerPadding.calculateBottomPadding()
                    ),
                enterTransition = { androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(300)) },
                exitTransition = { androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(300)) },
                popEnterTransition = { androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(300)) },
                popExitTransition = { androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(300)) }
            ) {
                composable<LoginRoute> {
                    LoginScreen()
                }

            composable<SignUpRoute> {
                SignUpScreen(
                    onSignUpComplete = {
                        authViewModel.markProfileCreated()
                        if (isOnboardingComplete != true) {
                            navController.navigate(OnboardingRoute) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        } else {
                            navController.navigate(HomeRoute) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        }
                    }
                )
            }
            
            composable<OnboardingRoute> {
                OnboardingScreen(
                    onOnboardingComplete = { 
                        if (currentUser == null) {
                            navController.navigate(LoginRoute) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        } else if (hasProfile == false) {
                            navController.navigate(SignUpRoute) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        } else {
                            navController.navigate(HomeRoute) {
                                popUpTo(navController.graph.id) { inclusive = true }
                            }
                        }
                    }
                )
            }
            
            composable<HomeRoute> {
                HomeScreen(
                    onNavigateToMedicationAdd = { navController.navigate(MedicationAddEditRoute()) },
                    onNavigateToMedicationList = { 
                        navController.navigate(MedicationListRoute) {
                            popUpTo(HomeRoute) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToGlucoseAdd = { navController.navigate(GlucoseAddEditRoute()) },
                    onNavigateToGlucoseList = { navController.navigate(GlucoseListRoute) },
                    onNavigateToLifestyleAdd = { navController.navigate(LifestyleAddEditRoute()) },
                    onNavigateToLifestyleList = { navController.navigate(LifestyleListRoute) },
                    onNavigateToReport = { navController.navigate(ReportRoute) },
                    onNavigateToProfile = { navController.navigate(ProfileRoute) }
                )
            }
            
            composable<CalendarRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    com.example.ui.screens.calendar.CalendarScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<MedicationListRoute> {
                MedicationListScreen(
                    onNavigateToMedicationAdd = { navController.navigate(MedicationAddEditRoute()) },
                    onNavigateToMedicationEdit = { id -> navController.navigate(MedicationAddEditRoute(id)) }
                )
            }
            
            composable<MedicationAddEditRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<MedicationAddEditRoute>()
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    MedicationAddEditScreen(
                        medicationId = route.medicationId,
                        onNavigateBack = { navController.popBackStack() },
                        onNavigateToSettings = { navController.navigate(SettingsRoute) }
                    )
                }
            }
            
            composable<RecordTabRoute> {
                com.example.ui.screens.record.RecordTabScreen(
                    onNavigateToGlucoseList = { navController.navigate(GlucoseListRoute) },
                    onNavigateToLifestyleList = { navController.navigate(LifestyleListRoute) },
                    onNavigateToGlucoseAdd = { navController.navigate(GlucoseAddEditRoute()) },
                    onNavigateToLifestyleAdd = { focus: String? -> navController.navigate(LifestyleAddEditRoute(focusTab = focus)) }
                )
            }
            
            composable<GlucoseListRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    GlucoseListScreen(
                        onNavigateToGlucoseAdd = { navController.navigate(GlucoseAddEditRoute()) },
                        onNavigateToGlucoseEdit = { id -> navController.navigate(GlucoseAddEditRoute(id)) },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<GlucoseAddEditRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<GlucoseAddEditRoute>()
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    GlucoseAddEditScreen(
                        recordId = route.recordId,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<LifestyleListRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    LifestyleListScreen(
                        onNavigateToLifestyleAdd = { navController.navigate(LifestyleAddEditRoute()) },
                        onNavigateToLifestyleEdit = { id -> navController.navigate(LifestyleAddEditRoute(id)) },
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<LifestyleAddEditRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<LifestyleAddEditRoute>()
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    LifestyleAddEditScreen(
                        recordId = route.recordId,
                        focusTab = route.focusTab,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<ReportRoute> {
                ReportScreen(
                    onNavigateToArchive = { navController.navigate(ReportArchiveRoute) },
                    onNavigateToSettings = { navController.navigate(SettingsRoute) },
                    onNavigate = { target -> 
                        runCatching {
                            when (target) {
                                com.example.data.ai.TipTarget.ALARM -> navController.navigate(SettingsRoute)
                                com.example.data.ai.TipTarget.GLUCOSE_RECORD -> navController.navigate(GlucoseAddEditRoute())
                                com.example.data.ai.TipTarget.MEAL_RECORD -> navController.navigate(LifestyleAddEditRoute())
                                com.example.data.ai.TipTarget.LIFESTYLE_RECORD -> navController.navigate(LifestyleAddEditRoute())
                            }
                        }.onFailure { android.util.Log.e("Navigation", "navigation failed", it) }
                    }
                )
            }
            
            composable<ReportArchiveRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    ReportArchiveScreen(
                        onNavigateBack = { navController.popBackStack() },
                        onNavigate = { target -> 
                            runCatching {
                                when (target) {
                                    com.example.data.ai.TipTarget.ALARM -> navController.navigate(SettingsRoute)
                                    com.example.data.ai.TipTarget.GLUCOSE_RECORD -> navController.navigate(GlucoseAddEditRoute())
                                    com.example.data.ai.TipTarget.MEAL_RECORD -> navController.navigate(LifestyleAddEditRoute())
                                    com.example.data.ai.TipTarget.LIFESTYLE_RECORD -> navController.navigate(LifestyleAddEditRoute())
                                }
                            }.onFailure { android.util.Log.e("Navigation", "navigation failed", it) }
                        }
                    )
                }
            }
            
            composable<MoreTabRoute> {
                MoreTabScreen(
                    onNavigateToSettings = { navController.navigate(SettingsRoute) },
                    onNavigateToOnboarding = { navController.navigate(OnboardingRoute) },
                    onNavigateToCustomerSupport = { navController.navigate(CustomerSupportRoute) },
                    onNavigateToProfile = { navController.navigate(ProfileRoute) }
                )
            }
            
            composable<CustomerSupportRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    CustomerSupportScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<SettingsRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    SettingsScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
            
            composable<ProfileRoute> {
                com.example.ui.components.SwipeToBackWrapper(onNavigateBack = { navController.popBackStack() }) {
                    ProfileScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        }
    }
}

@Composable
fun ForceUpdateScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Notifications,
                contentDescription = null,
                modifier = Modifier.size(80.dp),
                tint = AppleBlue
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "앱 업데이트 안내",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Slate900
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "더 나은 서비스와 안정적인 환경을 위해 시급한 업데이트가 필요합니다. 테스트를 위해 새 버전의 APK를 받아 계속 진행해 주세요.",
                style = MaterialTheme.typography.bodyLarge,
                color = Slate600,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 24.sp
            )
            Spacer(modifier = Modifier.height(48.dp))
            androidx.compose.material3.Button(
                onClick = { /* Store link will be added later when published */ },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = AppleBlue),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "업데이트 하러 가기",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}
