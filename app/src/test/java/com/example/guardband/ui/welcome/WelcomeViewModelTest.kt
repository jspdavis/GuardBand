package com.example.guardband.ui.welcome

import com.example.guardband.testing.FakeWelcomePrefs
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Welcome: Get started records the phone has seen it, then goes to Login. */
class WelcomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `get started marks Welcome seen and goes to Login`() = runTest {
        val prefs = FakeWelcomePrefs()
        val viewModel = WelcomeViewModel(prefs)

        viewModel.onGetStartedClicked()

        assertTrue(prefs.isSeen())
        assertEquals(1, prefs.writes)
        assertEquals(WelcomeEvent.NavigateToLogin, viewModel.events.first())
    }

    @Test
    fun `opening the screen records nothing`() {
        val prefs = FakeWelcomePrefs()

        WelcomeViewModel(prefs)

        assertFalse(prefs.isSeen())
        assertEquals(0, prefs.writes)
    }
}
