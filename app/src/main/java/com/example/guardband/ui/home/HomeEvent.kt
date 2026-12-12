package com.example.guardband.ui.home

/** One-shot events emitted by [HomeViewModel]. */
sealed interface HomeEvent {
    object NavigateToLogin : HomeEvent
    object ShowSettings : HomeEvent

    /**
     * Open Alert notifications over Settings, from the watch's ongoing
     * notification, so Back from it lands on Settings as it does when the
     * row is tapped.
     */
    object ShowAlertNotifications : HomeEvent
    object ShowNotifications : HomeEvent

    /** Switch to the Safety tab; the section is [HomeViewModel.safetySection]. */
    object ShowContacts : HomeEvent

    /** Switch to the Track tab (the Safety tab's View Map, 2026-12-12); the band is already chosen. */
    object ShowTrack : HomeEvent

    /**
     * A guarded band's panic (2026-12-12): Track, from whichever screen of
     * the host is showing. The Circle and band are already chosen in the
     * selection stores, so Track shows the panic and its red state. Sent
     * once per panic ([PanicAutoNav]).
     */
    data class ShowPanicOnTrack(val bandId: String, val sequenceId: Long) : HomeEvent

    /** Open the full alert history, from the Track tab's recent-alerts panel. */
    object ShowAlertHistory : HomeEvent

    /**
     * Open the Incident view of the panic numbered [panicSequenceId]. Only
     * [HomeViewModel.onOpenIncident] sends it, for every entry point.
     */
    data class ShowIncident(val panicSequenceId: Long) : HomeEvent


    /**
     * This account's deletion did not finish: its data is gone and its sign-in
     * is not. Leave the tabs for Account information, which offers to finish.
     */
    object ResumeDeletion : HomeEvent

    /**
     * A password account whose email is not verified yet. Leave the tabs for
     * the verification gate; nothing in the app is usable until it clears.
     */
    object RequireEmailVerification : HomeEvent

    /**
     * The account has no consent record (a Console-made account, or a Google
     * account whose record went missing). Leave for the consent screen; the
     * tabs are never shown to it.
     */
    object RequireConsent : HomeEvent

    /**
     * The account has agreed but not finished setting up: no role yet, or a
     * wearer with no band or no Circle. Leave for onboarding, which comes back
     * to Home when it is done.
     */
    object RequireOnboarding : HomeEvent

    /**
     * The gate is open and a `/join` link is waiting on this phone: open the
     * join step with its code filled in.
     */
    object ShowJoinCircle : HomeEvent

    /**
     * The gate is open and a waiting `/join` link is for a Circle this
     * account is **already in** (2026-12-07): no join screen. Track is shown
     * on that Circle's band (already chosen in the selection stores) and
     * [message] says why.
     */
    data class ShowCircleOnTrack(val message: String) : HomeEvent

    /** The alert-notifications offer: ask for `POST_NOTIFICATIONS` (API 33+). */
    object RequestNotificationPermission : HomeEvent

    /** The offer turned the switch on and the phone allows it: start the alert watch. */
    object StartAlertWatch : HomeEvent

    /** The offer met a blocked phone: open this app's notification settings. */
    object OpenNotificationSettings : HomeEvent
}
