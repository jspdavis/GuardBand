package com.example.guardband.ui.login

/** Render state for [LoginActivity]. */
data class LoginUiState(
    /**
     * True from the moment the Google button is tapped until the sign-in
     * settles, including while the account chooser is on screen. Blocks a
     * second tap.
     */
    val isGoogleLoading: Boolean = false
)
