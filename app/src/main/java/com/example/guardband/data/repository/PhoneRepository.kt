package com.example.guardband.data.repository

import kotlinx.coroutines.flow.Flow

/**
 * The signed-in account's own mobile number (2026-12-10): asked for in
 * onboarding, edited on the Device tab, shared with the wearer of every
 * Circle the account guards ([PhoneWritePlan]), and never added as one of
 * its own text contacts ([SafetyContactRules.Problem.OWN_NUMBER]).
 *
 * Unverified, and optional: no screen requires it.
 *
 * Nothing here logs a number.
 */
interface PhoneRepository {

    /**
     * The stored number in its stored form, or null when there is none (or
     * it is not one the app could store). Live. Fails with a [PhoneError].
     */
    fun observeOwnPhone(): Flow<Result<String?>>

    /**
     * The number on the Firebase account, in its stored form, to start the
     * phone step with; null when it has none (a Google account usually has
     * none) or it is not a Philippine mobile. Read from the session; no network.
     */
    fun suggestedPhone(): String?

    /**
     * Stores [raw] (blank removes the number) with every Circle copy in one
     * write. Returns what is now stored. Fails with [PhoneError.Invalid]
     * before anything is written when it is not a Philippine mobile.
     */
    suspend fun savePhone(raw: String?): Result<String?>
}

/** Typed failures of [PhoneRepository]. Carries no Firebase text. */
sealed class PhoneError : Exception() {
    object NotSignedIn : PhoneError()

    /** Not a Philippine mobile. Nothing was written. */
    object Invalid : PhoneError()

    object PermissionDenied : PhoneError()

    /** A read had no answer: nothing was sent. */
    object Network : PhoneError()

    /** The write was sent but not confirmed in time; it may still land. */
    object Unconfirmed : PhoneError()

    override fun fillInStackTrace(): Throwable = this
}
