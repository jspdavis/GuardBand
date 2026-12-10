package com.example.guardband.data.repository

/**
 * A typed emergency-contact failure, carried by [Result.failure].
 *
 * Carries no message, for the same reason [AuthError] does not: the wording
 * belongs to the screen, so each ViewModel maps these to its own `MSG_*`
 * constants. (Before this existed, the contact repository put user-facing text
 * in the exception message and the Contacts tab read `error.message` — which
 * meant a Firebase string could reach a Toast.)
 *
 * Extends [Exception] only so `Result.failure` accepts it.
 */
sealed class ContactError : Exception() {

    /** No signed-in user, so there is no `users/{uid}` to read or write. */
    object NotSignedIn : ContactError()

    /** The contact id is not under this user. Also covers a concurrent delete. */
    object NotFound : ContactError()

    /**
     * The name or phone failed [SafetyContactRules] (the old sign-up path:
     * [com.example.guardband.utils.InputValidator]).
     *
     * The repository checks even though the dialog does: the repository is the
     * only layer every caller goes through, and the stored form of a number is
     * a storage guarantee rather than a presentation one.
     */
    object Validation : ContactError()

    /**
     * The contact's phone matches the signed-in user's own phone.
     *
     * Storing it would mean the band sends an emergency SMS to its own
     * wearer's phone, which helps nobody. The Safety tab's check
     * ([SafetyContactRules.Problem.OWN_NUMBER], 2026-12-10) compares stored
     * forms against `users/{uid}/phone`; the old sign-up path's
     * [ContactFields.validated] compares E.164 forms.
     */
    object SelfPhone : ContactError()

    /**
     * An add when [SafetyContactRules.MAX_CONTACTS] or more are stored. Never
     * an edit or a delete: an account over the cap from before it can still
     * fix or remove what it has.
     */
    object MaximumContacts : ContactError()

    /** Another stored contact already has this number ([SafetyContactRules.isDuplicate]). */
    object Duplicate : ContactError()

    /** Rejected by the Security Rules. Distinct from [NotSignedIn]: the session is fine. */
    object PermissionDenied : ContactError()

    object Network : ContactError()

    /**
     * The write was sent but not confirmed in time (2026-12-09). It is
     * queued, and may still land when the phone reconnects; it may not. Not
     * a failure for certain, so it is worded as such, and nothing retries it.
     */
    object Unconfirmed : ContactError()

    /**
     * Anything unmapped. [code] is the Realtime Database's numeric error code
     * when there was one; it is never shown to the user and never logged.
     */
    data class Unknown(val code: Int?) : ContactError()

    /** Suppressed for the same reason as [AuthError.fillInStackTrace]. */
    override fun fillInStackTrace(): Throwable = this
}
