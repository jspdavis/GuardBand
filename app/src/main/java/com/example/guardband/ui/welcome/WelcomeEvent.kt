package com.example.guardband.ui.welcome

/** One-shot events emitted by [WelcomeViewModel]. */
sealed interface WelcomeEvent {
    object NavigateToLogin : WelcomeEvent
}
