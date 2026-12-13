package com.example.ui.screens.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.YakSokTextField
import com.example.ui.theme.AppleBlue
import com.example.ui.theme.BackgroundColor
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate50
import com.example.ui.theme.Slate700
import com.example.data.local.entity.UserProfile
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.YakSokApplication
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SignUpViewModel(private val application: YakSokApplication) : ViewModel() {
    private val accountContainer = application.container

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T {
                val application = checkNotNull(extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]) as YakSokApplication
                return SignUpViewModel(application) as T
            }
        }
    }

    var age by mutableStateOf("")
    var gender by mutableStateOf("")
    var diabetesType by mutableStateOf("제2형 당뇨")
    var targetHbA1c by mutableStateOf("6.5")
    
    var isSaving by mutableStateOf(false)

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
            targetHbA1c = targetHbA1c
        )

        isSaving = true
        accountContainer.firestoreManager.saveUserProfile(
            profile = profile,
            onSuccess = {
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
                
                // Creating a profile does not authorize uploading this device's historical records.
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
fun SignUpScreen(
    onSignUpComplete: () -> Unit,
    viewModel: SignUpViewModel = viewModel(factory = SignUpViewModel.Factory)
) {
    var errorMessage by remember { mutableStateOf("") }
    
    val genderOptions = listOf("남성", "여성")
    
    val diabetesOptions = listOf("제1형 당뇨", "제2형 당뇨", "임신성 당뇨", "당뇨 전단계", "해당 없음")
    var typeExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("추가 정보 입력", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = BackgroundColor)
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Color.White,
                shadowElevation = 12.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 8.dp)
                ) {
                    Button(
                        onClick = {
                            viewModel.saveProfile(
                                onSuccess = { onSignUpComplete() },
                                onFail = { errorMessage = it.message ?: "저장 실패" }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        enabled = !viewModel.isSaving,
                        colors = ButtonDefaults.buttonColors(containerColor = AppleBlue),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (viewModel.isSaving) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
                        } else {
                            Text("시작하기", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        },
        containerColor = BackgroundColor
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            YakSokTextField(
                value = viewModel.age,
                onValueChange = { viewModel.age = it.take(3) },
                label = "나이",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            )
            
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "성별",
                    modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                    color = Slate700,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    genderOptions.forEach { option ->
                        val selected = viewModel.gender == option
                        OutlinedButton(
                            onClick = {
                                viewModel.gender = option
                                errorMessage = ""
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, if (selected) AppleBlue else Slate200),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) AppleBlue else Slate50,
                                contentColor = if (selected) Color.White else Slate700
                            )
                        ) {
                            Text(option, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            @OptIn(ExperimentalMaterial3Api::class)
            ExposedDropdownMenuBox(
                expanded = typeExpanded,
                onExpandedChange = { typeExpanded = it }
            ) {
                YakSokTextField(
                    value = viewModel.diabetesType,
                    onValueChange = {},
                    readOnly = true,
                    label = "당뇨 유형",
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = typeExpanded,
                    onDismissRequest = { typeExpanded = false }
                ) {
                    diabetesOptions.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option) },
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
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            )

            if (errorMessage.isNotEmpty()) {
                Text(errorMessage, color = Color.Red, fontSize = 12.sp)
            }
        }
    }
}
