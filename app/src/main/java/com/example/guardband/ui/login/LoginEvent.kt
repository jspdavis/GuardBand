package com.example.guardband.ui.login

/** One-shot events emitted by [LoginViewModel]. */
sealed interface LoginEvent {
    data class ShowMessage(val text: String) : LoginEvent
    object NavigateToLoadingHome : LoginEvent

    /** Ask the Activity to open the Google account chooser. */
    object RequestGoogleIdToken : LoginEvent
}
