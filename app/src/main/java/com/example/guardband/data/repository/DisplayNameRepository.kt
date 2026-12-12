package com.example.guardband.data.repository

/**
 * The signed-in account's display name (2026-12-12): a nickname shown to its
 * Circles in place of its name, edited on the Device tab
 * ([DisplayNameWritePlan]). None stored means the first name shows.
 *
 * The stored value is read with the profile
 * ([UserProfileRepository.fetchProfile], `User.displayName`); this only
 * writes.
 *
 * Nothing here logs a name.
 */
interface DisplayNameRepository {

    /**
     * Stores [raw] (blank removes it, so the first name shows) with every
     * Circle copy in one write. Returns what is now stored. Fails with
     * [DisplayNameError.TooLong] or [DisplayNameError.Invalid] before anything
     * is written.
     */
    suspend fun saveDisplayName(raw: String?): Result<String?>
}

/** Typed failures of [DisplayNameRepository]. Carries no Firebase text. */
sealed class DisplayNameError : Exception() {
    object NotSignedIn : DisplayNameError()

    /** Longer than [DisplayNameWritePlan.MAX_LENGTH]. Nothing was written. */
    object TooLong : DisplayNameError()

    /** Holds a control character. Nothing was written. */
    object Invalid : DisplayNameError()

    object PermissionDenied : DisplayNameError()

    /** A read had no answer: nothing was sent. */
    object Network : DisplayNameError()

    /** The write was sent but not confirmed in time; it may still land. */
    object Unconfirmed : DisplayNameError()

    override fun fillInStackTrace(): Throwable = this
}
