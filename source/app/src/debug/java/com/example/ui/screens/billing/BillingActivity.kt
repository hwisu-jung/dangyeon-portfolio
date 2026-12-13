package com.example.ui.screens.billing

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.YakSokApplication
import com.example.ui.screens.auth.GuestAccountLink
import com.example.ui.screens.auth.LoginScreen
import com.example.ui.theme.YakSokDMTheme
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

class BillingActivity : ComponentActivity() {
    private lateinit var model: BillingViewModel
    private var loginVisible by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                BillingViewModel(application) as T
        })[BillingViewModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.effects.collect { effect ->
                    when (effect) {
                        is BillingEffect.Launch -> model.launch(this@BillingActivity, effect)
                        BillingEffect.Login -> loginVisible = true
                        BillingEffect.Manage -> runCatching { startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/account/subscriptions?sku=sub_dangyeon_plus&package=com.aistudio.yaksokdm.xkzqpb"))) }
                        BillingEffect.Exit -> finish()
                    }
                }
            }
        }
        setContent {
            YakSokDMTheme {
                val state by model.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.signedIn) { if (state.signedIn) loginVisible = false }
                BackHandler { if (loginVisible) loginVisible = false else model.handle(BillingEvent.Back) }
                if (loginVisible && FirebaseAuth.getInstance().currentUser?.isAnonymous == true) {
                    AlertDialog(onDismissRequest = { loginVisible = false }, title = { Text("Google 계정 연결") },
                        text = { GuestAccountLink() }, confirmButton = { TextButton(onClick = { loginVisible = false }) { Text("닫기") } })
                } else if (loginVisible) {
                    LoginScreen()
                } else BillingScreen(state, model::handle)
            }
        }
    }
    override fun onResume() { super.onResume(); if (::model.isInitialized) model.restore() }
}
