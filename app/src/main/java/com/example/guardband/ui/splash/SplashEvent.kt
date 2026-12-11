package com.example.guardband.ui.splash

/** One-shot events emitted by [SplashViewModel]. */
sealed interface SplashEvent {
    object NavigateToLogin : SplashEvent
    /** A fresh install, signed out: Welcome first, then Login. */
    object NavigateToWelcome : SplashEvent
    object NavigateToHome : SplashEvent
}
