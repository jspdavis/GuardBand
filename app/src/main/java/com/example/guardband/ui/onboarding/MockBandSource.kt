package com.example.guardband.ui.onboarding

/**
 * "Use this phone's mock band" on the pair step: the id of the debug Mock
 * Sender's band on this phone, so a demo can pair without typing it.
 *
 * **Debug builds only.** `MockBandSources.create` lives twice, once per
 * source set: `app/src/debug` returns the real one (the Mock Sender's own
 * anonymous band identity), `app/src/release` returns null, and the buttons
 * are then never shown. Nothing in `main` can name the Mock Sender.
 *
 * The band signs in on its own, over REST, as a Firebase anonymous user whose
 * uid is the band id; the app's Google session is never touched. Pairing then
 * claims that id under the Google session, which is what the rules require:
 * the band writes as itself, its owner is a non-anonymous account.
 *
 * **When to make a new identity is [OnboardingViewModel]'s call**, at most
 * once per tap: after [MockBandError.IdentityGone], or when another account
 * already owns the id. A new identity is a new id; an owned id is never taken
 * over (`ownerUid` is write-once, and the rules refuse it anyway).
 */
interface MockBandSource {

    /**
     * This phone's mock band id, signing the band in (or up, if it has none).
     * Fails with a [MockBandError]; the stored identity is kept either way.
     */
    suspend fun bandId(): Result<String>

    /**
     * Forgets the stored identity and signs up a new one: a new band id. The
     * old anonymous user is left in Firebase Auth, unused. Fails with
     * [MockBandError.Unavailable].
     */
    suspend fun newBandId(): Result<String>
}

/**
 * Why the mock band could not sign in. Carries no message, like
 * [com.example.guardband.data.repository.BandError]: the debug source writes
 * the reason to Logcat (tag `MockBand`), and the Mock Sender shows it.
 */
sealed class MockBandError : Exception() {

    /**
     * Firebase no longer knows the stored identity (`USER_NOT_FOUND`, a
     * revoked or invalid refresh token): it was deleted, typically by a
     * Console cleanup. Recovered silently with a new identity.
     */
    object IdentityGone : MockBandError()

    /**
     * Anything else: offline, Anonymous sign-in turned off, a quota, a
     * disabled identity. The stored identity is kept.
     */
    object Unavailable : MockBandError()

    override fun fillInStackTrace(): Throwable = this
}
