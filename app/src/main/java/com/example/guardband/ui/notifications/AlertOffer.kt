package com.example.guardband.ui.notifications

/**
 * Why the alert-notifications offer is asking (2026-12-11). Alerts, and a
 * primary guardian's panic alarm, reach a phone only while its alert watch
 * runs, which is opt-in (Settings → Alert notifications), and being made a
 * primary guardian does not turn it on. So the app asks at the moments a
 * band becomes this account's to hear from: setup's join and pairing
 * (onboarding), and a promotion to primary guardian (the Home host).
 *
 * [AlertOfferFlow] holds the one on screen; [AlertOfferDialog] draws it.
 */
sealed interface AlertOffer {

    /** A guardian just joined the Circle of [wearerName] (a first name; "" when the record holds none). */
    data class Guardian(val wearerName: String) : AlertOffer

    /** A wearer just paired a band, in the gate mode's setup. */
    object Wearer : AlertOffer

    /**
     * [wearerName] made this account one of their primary guardians
     * (Batch A): its phone rings for their panic, but only with the watch on.
     */
    data class Primary(val wearerName: String) : AlertOffer

    /** "Turn on" was chosen, but the phone blocks the app's notifications: its settings are the way. */
    object Blocked : AlertOffer
}
