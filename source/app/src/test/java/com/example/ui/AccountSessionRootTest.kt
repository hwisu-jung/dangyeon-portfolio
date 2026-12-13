package com.example.ui

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AccountSessionRootTest {
    @get:Rule val compose = createComposeRule()
    class RecordViewModel : ViewModel() {
        var cleared = false
        var record = ""
        override fun onCleared() { cleared = true }
    }
    private val defaults = object : HasDefaultViewModelProviderFactory {
        override val defaultViewModelProviderFactory = ViewModelProvider.NewInstanceFactory()
    }

    @Test
    fun logoutAndAccountSwitchClearPreviousViewModelsBeforeDisplayingNewRecords() {
        val uid = mutableStateOf<String?>("A")
        lateinit var shown: RecordViewModel
        compose.setContent {
            AccountSessionContent(uid.value, defaults) { shown = viewModel() }
        }
        lateinit var a: RecordViewModel
        compose.runOnIdle { a = shown; a.record = "private A"; uid.value = null }
        compose.runOnIdle {
            assertTrue(a.cleared)
            assertNotSame(a, shown)
            assertEquals("", shown.record)
            uid.value = "B"
        }
        compose.runOnIdle {
            assertEquals("", shown.record)
            assertNotSame(a, shown)
        }
    }
}
