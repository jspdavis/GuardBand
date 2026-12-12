package com.example.guardband.data.model

/**
 * A registered GuardBand user as seen by the UI layer.
 *
 * Has no password field: credentials never leave the data layer.
 *
 * @param id       Unique user identifier.
 * @param name     Full display name entered during sign-up.
 * @param email    The account's email address.
 * @param photoUrl The session's profile photo link as Firebase Auth reports
 *   it, or null. Display only: it is never written to the database, and
 *   whether it is shown at all is `ui/avatar/AvatarPhoto`'s decision.
 * @param displayName The nickname the account chose for its Circles
 *   (`users/{uid}/displayName`, 2026-12-12), or null when it chose none and
 *   its first name shows. Only the stored profile fills it; the session never
 *   does. See `DisplayNameWritePlan`.
 */
data class User(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val displayName: String? = null
)
