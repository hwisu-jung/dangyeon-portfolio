package com.example.data.auth

import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.CancellationException
import com.google.firebase.auth.FirebaseAuthInvalidUserException

class AuthManager(private val context: Context) {
    private val auth = FirebaseAuth.getInstance()
    private val _currentUser = MutableStateFlow<FirebaseUser?>(auth.currentUser)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    init {
        auth.addAuthStateListener { firebaseAuth ->
            if (_currentUser.value?.uid != firebaseAuth.currentUser?.uid) {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancelAll()
            }
            _currentUser.value = firebaseAuth.currentUser
        }
    }

    suspend fun verifyUserStatus() {
        val checkedUser = auth.currentUser ?: return
        try {
            checkedUser.reload().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthInvalidUserException) {
            if (auth.currentUser?.uid == checkedUser.uid) signOut()
        } catch (e: Exception) {
            Log.w("AuthManager", "User verification deferred; keeping the offline session", e)
        }
    }

    val deviceId: String by lazy {
        val prefs = context.getSharedPreferences("yaksok_prefs", Context.MODE_PRIVATE)
        prefs.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }
    }

    fun getGoogleSignInClient(): GoogleSignInClient? {
        // Configure Google Sign In
        // You must specify the web client ID (from google-services.json)
        // Usually it's R.string.default_web_client_id generated automatically.
        val contextRes = context.resources
        val configuredWebClientId = try {
            contextRes.getString(
                contextRes.getIdentifier("default_web_client_id", "string", context.packageName)
            )
        } catch (e: Exception) {
            null
        }
        val defaultWebClientId = resolveGoogleWebClientId(
            configuredWebClientId, com.google.firebase.FirebaseApp.getInstance().options.projectId
        ) ?: return null

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(defaultWebClientId)
            .requestEmail()
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    suspend fun signInWithGoogleCredential(idToken: String): Result<FirebaseUser> {
        return try {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val authResult = auth.signInWithCredential(credential).await()
            val user = authResult.user
            _currentUser.value = user
            if (user != null) {
                Result.success(user)
            } else {
                Result.failure(Exception("Google Sign-In failed: Null user"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AuthManager", "Google Sign-In error", e)
            Result.failure(e)
        }
    }

    suspend fun signInAnonymously(): Result<FirebaseUser> {
        return try {
            val authResult = auth.signInAnonymously().await()
            val user = authResult.user
            _currentUser.value = user
            if (user != null) {
                Result.success(user)
            } else {
                Result.failure(Exception("Guest Sign-In failed"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AuthManager", "Guest Sign-In error", e)
            Result.failure(e)
        }
    }

    /** Called only after the user explicitly chooses to retain guest records with Google. */
    suspend fun linkGuestToGoogle(idToken: String, expectedGuestUid: String): Result<FirebaseUser> {
        val guest = auth.currentUser?.takeIf { it.isAnonymous && it.uid == expectedGuestUid }
            ?: return Result.failure(IllegalStateException("게스트 계정이 아닙니다."))
        return try {
            val result = guest.linkWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
            Result.success(requireNotNull(result.user))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never switch accounts or copy records when the credential already belongs to another UID.
            Result.failure(e)
        }
    }

    fun signOut() {
        auth.signOut()
        getGoogleSignInClient()?.signOut()
    }
}
