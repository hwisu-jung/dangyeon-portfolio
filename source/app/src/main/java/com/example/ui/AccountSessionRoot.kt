package com.example.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.example.YakSokApplication

/** Drop the entire navigation/ViewModel tree when identity changes, including in-flight jobs. */
@Composable
fun AccountSessionRoot(activity: ComponentActivity) {
    val app = activity.application as YakSokApplication
    val user by app.authManager.currentUser.collectAsState()
    LaunchedEffect(user?.uid) { com.example.worker.GlucoseBackupWorker.resume(app, user?.uid) }
    AccountSessionContent(user?.uid, activity) { YakSokApp() }
}

@Composable
internal fun AccountSessionContent(
    uid: String?,
    defaults: HasDefaultViewModelProviderFactory,
    content: @Composable () -> Unit
) {
    key(uid) {
        val owner = remember {
            object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore = ViewModelStore()
                override val defaultViewModelProviderFactory = defaults.defaultViewModelProviderFactory
                override val defaultViewModelCreationExtras = defaults.defaultViewModelCreationExtras
            }
        }
        DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
    }
}
