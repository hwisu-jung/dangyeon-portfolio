package com.example.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import android.net.Uri
import coil.compose.AsyncImage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.example.ui.theme.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import com.example.YakSokApplication
import com.example.data.local.entity.UserProfile
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.YakSokTextField

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

class ProfileViewModel(private val application: YakSokApplication) : ViewModel() {
    private val accountContainer = application.container
    private val photos = com.example.data.auth.LocalProfilePhoto(application, accountContainer.ownerUid)
    var isSelectingPhoto by mutableStateOf(false)
        private set

    fun selectPhoto(uri: Uri, onFail: (Exception) -> Unit) {
        if (isSelectingPhoto) return
        isSelectingPhoto = true
        viewModelScope.launch {
            try {
                profileImageUri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    application.contentResolver.openInputStream(uri)?.use { input ->
                        photos.save(input) {
                            check(com.example.data.auth.AccountStorage.ownsSession(accountContainer.ownerUid,
                                accountContainer.authManager.currentUser.value?.uid)) { "로그인 계정이 변경되었습니다." }
                        }
                    } ?: throw IllegalArgumentException("사진을 읽을 수 없습니다.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { onFail(e) }
            finally { isSelectingPhoto = false }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T {
                val app = checkNotNull(extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]) as YakSokApplication
                return ProfileViewModel(app) as T
            }
        }
    }

    var isLoading by mutableStateOf(true)
    var isSaving by mutableStateOf(false)

    var age by mutableStateOf("")
    var gender by mutableStateOf("")
    var diabetesType by mutableStateOf("제2형 당뇨")
    var targetHbA1c by mutableStateOf("6.5")
    var profileImageUri by mutableStateOf<Uri?>(null)

    init {
        viewModelScope.launch {
            val profile = try {
                accountContainer.firestoreManager.getUserProfile()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { null }
            if (profile != null) {
                age = profile.age ?: ""
                gender = ProfileGender.fromStoredOrLegacy(profile.gender)?.storedValue.orEmpty()
                diabetesType = profile.diabetesType
                targetHbA1c = profile.targetHbA1c

            } else {
                // Not found, try to load from prefs just in case
                val context = application.applicationContext
                val prefs = accountContainer.profilePreferences
                age = prefs.getString("age", "") ?: ""
                gender = ProfileGender.fromStoredOrLegacy(prefs.getString("gender", ""))?.storedValue.orEmpty()
                diabetesType = prefs.getString("diabetesType", "제2형 당뇨") ?: "제2형 당뇨"
                targetHbA1c = prefs.getString("targetHbA1c", "6.5") ?: "6.5"

            }
            profileImageUri = photos.current()
            isLoading = false
        }
    }

    fun saveProfile(onSuccess: () -> Unit, onFail: (Exception) -> Unit) {
        if (age.isBlank() || gender.isBlank()) {
            onFail(Exception("필수 정보를 모두 입력해주세요."))
            return
        }

        val currentUser = accountContainer.authManager.currentUser.value

        val profile = UserProfile(
            uid = currentUser?.uid ?: "",
            google_name = currentUser?.displayName ?: "사용자",
            google_email = currentUser?.email ?: "",
            google_photo_url = currentUser?.photoUrl?.toString(),
            age = age,
            gender = gender,
            diabetesType = diabetesType,
            targetHbA1c = targetHbA1c,
            profileImageUri = profileImageUri?.toString()
        )
        isSaving = true
        accountContainer.firestoreManager.saveUserProfile(
            profile = profile,
            onSuccess = {
                // Also update SharedPreferences for local reads (like HomeScreen Avatar)
                val prefs = accountContainer.profilePreferences
                prefs.edit().apply {
                    putString("google_name", profile.google_name)
                    putString("google_email", profile.google_email)
                    profile.google_photo_url?.let { putString("google_photo_url", it) }
                    putString("age", age)
                    putString("gender", gender)
                    putString("diabetesType", diabetesType)
                    putString("targetHbA1c", targetHbA1c)
                    apply()
                }
                isSaving = false
                onSuccess()
            },
            onFailure = {
                isSaving = false
                onFail(it)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onNavigateBack: () -> Unit,
    viewModel: ProfileViewModel = viewModel(factory = ProfileViewModel.Factory)
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectPhoto(uri) { error ->
                Toast.makeText(context, error.message ?: "사진을 저장하지 못했습니다.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val diabetesOptions = listOf("제1형 당뇨", "제2형 당뇨", "임신성 당뇨", "당뇨 전단계", "해당 없음")
    var typeExpanded by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("프로필 설정", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "뒤로 가기")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = BackgroundColor
                )
            )
        },
        containerColor = BackgroundColor
    ) { paddingValues ->
        if (viewModel.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp)
                    .verticalScroll(scrollState)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Profile Icon
                Box(
                    modifier = Modifier
                        .size(112.dp)
                        .clickable(enabled = !viewModel.isSelectingPhoto) { photoPickerLauncher.launch("image/*") },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE2E8F0)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (viewModel.profileImageUri != null) {
                            val fallbackPainter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Default.Person)
                            coil.compose.AsyncImage(
                                model = coil.request.ImageRequest.Builder(LocalContext.current)
                                    .data(viewModel.profileImageUri)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "프로필 이미지",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                                placeholder = fallbackPainter,
                                error = fallbackPainter
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "프로필 이미지",
                                modifier = Modifier.size(80.dp),
                                tint = Color(0xFF94A3B8)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .padding(5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "사진 변경",
                            tint = AppleBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Text("사진은 선택하면 이 기기에만 저장됩니다. 다른 기기에는 복원되지 않습니다.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                // Inputs
                YakSokTextField(
                    value = viewModel.age,
                    onValueChange = { viewModel.age = it.take(3) },
                    label = "나이",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    })
                )

                GenderSelector(
                    selectedGender = viewModel.gender,
                    onGenderSelected = { viewModel.gender = it },
                    modifier = Modifier.fillMaxWidth()
                )

                ExposedDropdownMenuBox(
                    expanded = typeExpanded,
                    onExpandedChange = { typeExpanded = it }
                ) {
                    YakSokTextField(
                        value = viewModel.diabetesType,
                        onValueChange = {},
                        readOnly = true,
                        label = "당뇨 유형",
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(
                        expanded = typeExpanded,
                        onDismissRequest = { typeExpanded = false }
                    ) {
                        diabetesOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option, fontSize = 18.sp) },
                                onClick = {
                                    viewModel.diabetesType = option
                                    typeExpanded = false
                                }
                            )
                        }
                    }
                }

                YakSokTextField(
                    value = viewModel.targetHbA1c,
                    onValueChange = { viewModel.targetHbA1c = it.take(4) },
                    label = "목표 당화혈색소 (HbA1c %)",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    })
                )

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        viewModel.saveProfile(
                            onSuccess = {
                                Toast.makeText(context, "프로필이 저장되었습니다.", Toast.LENGTH_SHORT).show()
                                onNavigateBack()
                            },
                            onFail = {
                                Toast.makeText(context, "저장 실패: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    enabled = !viewModel.isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = AppleBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (viewModel.isSaving) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                    } else {
                        Text("저장하기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GenderSelector(
    selectedGender: String,
    onGenderSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = "성별",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            ),
            color = Slate700,
            modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ProfileGender.entries.forEach { option ->
                val selected = selectedGender == option.storedValue
                OutlinedButton(
                    onClick = { onGenderSelected(option.storedValue) },
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, if (selected) AppleBlue else Slate200),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selected) AppleBlue else Slate50,
                        contentColor = if (selected) Color.White else Slate700
                    )
                ) {
                    Text(option.label, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
            }
        }
    }
}
