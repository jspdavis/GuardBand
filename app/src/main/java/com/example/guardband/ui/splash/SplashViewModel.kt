package com.example.guardband.ui.splash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.ui.welcome.WelcomePrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Drives the splash countdown and the first auth gate. No UiState — the
 * screen is static.
 *
 * When the countdown ends, a signed-in user goes straight to Home. Everyone
 * else goes to Login, except on a phone that has never been through Welcome
 * (a fresh install, [WelcomePrefs]), which goes there first. A signed-in
 * user never sees Welcome. HomeViewModel re-checks the session (the second
 * gate).
 *
 * `isLoggedIn()` is Firebase's persisted user, which the SDK restores on its
 * own; the countdown gives it time to do so before the route is decided.
 *
 * The Activity starts the countdown in onResume and cancels it in onPause,
 * so it restarts from zero every time the screen resumes.
 */
class SplashViewModel(
    private val authRepository: AuthRepository,
    private val welcomePrefs: WelcomePrefs
) : ViewModel() {

    private val _events = Channel<SplashEvent>(Channel.BUFFERED)
    val events: Flow<SplashEvent> = _events.receiveAsFlow()

    private var countdownJob: Job? = null

    /** (Re)starts the [SPLASH_DELAY_MS] countdown, then emits the route for the session. */
    fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            delay(SPLASH_DELAY_MS)
            _events.send(
                when {
                    authRepository.isLoggedIn() -> SplashEvent.NavigateToHome
                    !welcomePrefs.isSeen() -> SplashEvent.NavigateToWelcome
                    else -> SplashEvent.NavigateToLogin
                }
            )
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
    }

    companion object {
        private const val SPLASH_DELAY_MS = 2000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SplashViewModel(
                    authRepository = RepositoryProvider.authRepository,
                    welcomePrefs = WelcomePrefs.from(checkNotNull(this[APPLICATION_KEY]))
                )
            }
        }
    }
}
