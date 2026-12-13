package com.example.ui.screens.auth

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.YakSokApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YakSokApplication
    private val container = app.container
    private val authManager = app.authManager
    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _hasProfile = MutableStateFlow<Boolean?>(null)
    val hasProfile = _hasProfile.asStateFlow()
    val currentUser = authManager.currentUser

    init {
        viewModelScope.launch {
            currentUser.collectLatest { user ->
                _hasProfile.value = null
                if (user == null || user.uid != container.ownerUid) {
                    _hasProfile.value = false
                    return@collectLatest
                }
                loadProfile()
            }
        }
    }

    private suspend fun loadProfile() {
        _error.value = null
        val prefs = container.profilePreferences
        try {
            val profile = container.firestoreManager.getUserProfile()
            if (authManager.currentUser.value?.uid != container.ownerUid) return
            if (profile != null) {
                prefs.edit()
                    .putString("google_name", profile.google_name)
                    .putString("google_email", profile.google_email)
                    .putString("google_photo_url", profile.google_photo_url)
                    .putString("age", profile.age)
                    .putString("gender", profile.gender)
                    .putString("diabetesType", profile.diabetesType)
                    .putString("targetHbA1c", profile.targetHbA1c)
                    .apply()
            }
            // Missing/incomplete profiles require completion, never deletion of health records.
            _hasProfile.value = profile != null && profile.age.isNotBlank() && profile.gender.isNotBlank()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val hasCachedProfile = !prefs.getString("age", null).isNullOrBlank() &&
                !prefs.getString("gender", null).isNullOrBlank()
            _hasProfile.value = if (hasCachedProfile) true else null
            _error.value = "프로필을 확인하지 못했습니다. 연결 후 다시 확인해주세요. 기존 기록은 보존됩니다."
        }
    }

    fun retryProfile() { viewModelScope.launch { loadProfile() } }

    fun verifyUserStatus() {
        viewModelScope.launch { authManager.verifyUserStatus() }
    }
    fun getGoogleSignInClient() = authManager.getGoogleSignInClient()

    fun signInWithGoogle(idToken: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val result = authManager.signInWithGoogleCredential(idToken)
            // AccountSessionRoot rebuilds navigation for the authenticated UID.
            // Never navigate using the old account's callback or upload its local records.
            if (result.isFailure) _error.value = "로그인에 실패했습니다. 다시 시도해주세요."
            _isLoading.value = false
        }
    }

    fun signInAsGuest() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            val result = authManager.signInAnonymously()
            if (result.isFailure) _error.value = "게스트 로그인에 실패했습니다. 연결 상태를 확인해주세요."
            _isLoading.value = false
        }
    }

    fun markProfileCreated() { _hasProfile.value = true }
    fun setError(message: String) { _error.value = message }
    fun signOut() {
        container.firestoreManager.removeProfileListener()
        authManager.signOut()
    }

    override fun onCleared() {
        container.firestoreManager.removeProfileListener()
        super.onCleared()
    }
}
