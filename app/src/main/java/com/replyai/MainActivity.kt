package com.replyai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.replyai.domain.repository.SettingsRepository
import com.replyai.service.AgentService
import com.replyai.ui.navigation.ReplyNavHost
import com.replyai.ui.theme.RA
import com.replyai.ui.theme.ReplyAITheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(settings: SettingsRepository) : ViewModel() {
    val theme = settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, "system")
    /** null mientras se lee DataStore (evita parpadeo del onboarding). */
    val onboardingDone = settings.onboardingDone.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val theme by vm.theme.collectAsStateWithLifecycle()
            val done by vm.onboardingDone.collectAsStateWithLifecycle()
            ReplyAITheme(theme) {
                Box(Modifier.fillMaxSize().background(RA.c.background)) {
                    done?.let { finished ->
                        LaunchedEffect(finished) { if (finished) AgentService.start(this@MainActivity) }
                        ReplyNavHost(startOnboarding = !finished)
                    }
                }
            }
        }
    }
}
