package com.example.guardband.ui.reset

/** One-shot events emitted by [ResetPasswordViewModel]. */
sealed interface ResetPasswordEvent {

    data class ShowMessage(val text: String) : ResetPasswordEvent

    /**
     * The password is changed. Go to [ResetSuccessActivity] with the back
     * stack cleared; it says so and leads on to Login.
     *
     * Carries no email and no password. The user signs in with what they just
     * chose, so nothing needs to be handed forward — and a credential in an
     * Intent extra is exactly what this flow avoids.
     */
    object NavigateToSuccess : ResetPasswordEvent

    /**
     * The link is unusable. Go to Login with the back stack cleared. The app
     * no longer requests reset emails (Google-only sign-in, 2026-12-05), so
     * there is no request screen to send the user back to.
     */
    object NavigateToLogin : ResetPasswordEvent
}
