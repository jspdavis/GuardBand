package com.example.guardband.ui.welcome

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * The Welcome screen: shown once, on a fresh install, between Splash and
 * Login ([com.example.guardband.ui.splash.SplashViewModel] decides). No
 * UiState, like Splash: the screen is static.
 *
 * Get started records that this phone has seen it, then goes to Login, so
 * the next launch goes straight there. Leaving with Back records nothing,
 * and the next launch shows Welcome again.
 */
class WelcomeViewModel(
    private val welcomePrefs: WelcomePrefs
) : ViewModel() {

    private val _events = Channel<WelcomeEvent>(Channel.BUFFERED)
    val events: Flow<WelcomeEvent> = _events.receiveAsFlow()

    fun onGetStartedClicked() {
        welcomePrefs.markSeen()
        viewModelScope.launch { _events.send(WelcomeEvent.NavigateToLogin) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                WelcomeViewModel(WelcomePrefs.from(checkNotNull(this[APPLICATION_KEY])))
            }
        }
    }
}
