package com.example.guardband.ui.onboarding

/**
 * "Use this phone's mock band" on the pair step: the id of the debug Mock
 * Sender's band on this phone, so a demo can pair without typing it.
 *
 * **Debug builds only.** `MockBandSources.create` lives twice, once per
 * source set: `app/src/debug` returns the real one (the Mock Sender's own
 * anonymous band identity), `app/src/release` returns null, and the button is
 * then never shown. Nothing in `main` can name the Mock Sender.
 *
 * The band signs in on its own, over REST, as a Firebase anonymous user whose
 * uid is the band id; the app's Google session is never touched. Pairing then
 * claims that id under the Google session, which is what the rules require:
 * the band writes as itself, its owner is a non-anonymous account.
 */
interface MockBandSource {

    /**
     * This phone's mock band id, signing the band up first if it has none.
     * A failure carries no text worth showing; the caller words it.
     */
    suspend fun bandId(): Result<String>
}
