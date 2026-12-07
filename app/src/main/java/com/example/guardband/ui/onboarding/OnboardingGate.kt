package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.UserRole
import com.example.guardband.ui.consent.ConsentGate

/**
 * Which onboarding step a signed-in account still owes before the tabs, if
 * any. **The one place that decides it**, pure so it is a plain JVM test.
 *
 * Home's gate reads the account's record and asks this; every step is a
 * screen, and every screen comes back through the gate, so an onboarding
 * abandoned halfway resumes at the right step on the next launch. An account
 * made before roles existed has consent and no role, so it meets [ROLE] once.
 *
 * The order is the design:
 * 1. [CONSENT] first, because everything after it stores data the notice
 *    covers (the role first of all).
 * 2. [ROLE]: guardian or wearer.
 * 3. A wearer must have a band ([PAIR_BAND]). A guardian needs none: with no
 *    Circle, Track shows "Join a circle".
 *
 * **A Circle is never a step (2026-12-07).** Creating one is optional: the
 * onboarding screen offers it straight after pairing, with "Skip for now",
 * and Track offers "Create a Circle" to a wearer who has none. Until then the
 * gate sent a wearer with a band and no Circle to a create step with a
 * prefilled name, so pairing from the Device tab after a removal made a
 * Circle with one tap. Nothing here counts Circles any more.
 *
 * Emergency contacts are **not** a step here either: onboarding offers them
 * after the create step (`OnboardingScreen.CONTACTS`, optional), but nothing
 * stored says whether that was reached, so no account is ever sent back to
 * it. They stay on the Safety tab and Track's prompt.
 *
 * Takes what was read, never a failed read: the caller turns "could not tell"
 * into a Retry, as the consent gate always has.
 */
object OnboardingGate {

    enum class Step { CONSENT, ROLE, PAIR_BAND, DONE }

    /**
     * @param consent the stored consent record, or null when there is none.
     * @param role the stored role, or null when none was chosen yet.
     * @param ownBand the band this account wears, or null.
     */
    fun nextStep(
        consent: ConsentRecord?,
        role: UserRole?,
        ownBand: String?
    ): Step = when {
        ConsentGate.needsConsent(consent) -> Step.CONSENT
        role == null -> Step.ROLE
        role == UserRole.WEARER && ownBand == null -> Step.PAIR_BAND
        else -> Step.DONE
    }
}
