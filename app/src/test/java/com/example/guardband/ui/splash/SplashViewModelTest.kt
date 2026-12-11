package com.example.guardband.ui.splash

import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeWelcomePrefs
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Splash's route when the countdown ends: Home for a session, Welcome for a
 * fresh install that is signed out, Login otherwise.
 */
class SplashViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun viewModel(signedIn: Boolean, welcomeSeen: Boolean) =
        SplashViewModel(
            authRepository = FakeAuthRepository(signedIn = signedIn),
            welcomePrefs = FakeWelcomePrefs(seen = welcomeSeen)
        )

    private suspend fun SplashViewModel.routeAfterCountdown(): SplashEvent {
        startCountdown()
        return events.first()
    }

    @Test
    fun `a fresh install that is signed out goes to Welcome`() = runTest {
        assertEquals(
            SplashEvent.NavigateToWelcome,
            viewModel(signedIn = false, welcomeSeen = false).routeAfterCountdown()
        )
    }

    @Test
    fun `a signed-out phone that has seen Welcome goes to Login`() = runTest {
        assertEquals(
            SplashEvent.NavigateToLogin,
            viewModel(signedIn = false, welcomeSeen = true).routeAfterCountdown()
        )
    }

    @Test
    fun `a session goes to Home, whether or not Welcome was seen`() = runTest {
        assertEquals(
            SplashEvent.NavigateToHome,
            viewModel(signedIn = true, welcomeSeen = false).routeAfterCountdown()
        )
        assertEquals(
            SplashEvent.NavigateToHome,
            viewModel(signedIn = true, welcomeSeen = true).routeAfterCountdown()
        )
    }

    @Test
    fun `nothing is emitted before the countdown ends, or after it is cancelled`() = runTest {
        val viewModel = viewModel(signedIn = false, welcomeSeen = false)
        val received = mutableListOf<SplashEvent>()
        val collector = launch { viewModel.events.collect { received += it } }

        viewModel.startCountdown()
        advanceTimeBy(1_999)
        assertTrue(received.isEmpty())

        viewModel.cancelCountdown()
        advanceUntilIdle()
        assertTrue(received.isEmpty())

        collector.cancel()
    }
}
