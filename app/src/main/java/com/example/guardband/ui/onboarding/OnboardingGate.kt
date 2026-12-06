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
 * 3. A wearer must have a band ([PAIR_BAND]), and then at least one Circle
 *    ([CREATE_CIRCLE]). A guardian needs neither: with no Circle, Track shows
 *    "Join a circle".
 *
 * Emergency contacts are **not** a step here, deliberately: onboarding offers
 * them right after a wearer's invite (`OnboardingScreen.CONTACTS`, optional),
 * but nothing stored says whether that was reached, so no account is ever
 * sent back to it. They stay on the Safety tab and Track's prompt.
 *
 * Takes what was read, never a failed read: the caller turns "could not tell"
 * into a Retry, as the consent gate always has.
 */
object OnboardingGate {

    enum class Step { CONSENT, ROLE, PAIR_BAND, CREATE_CIRCLE, DONE }

    /**
     * @param consent the stored consent record, or null when there is none.
     * @param role the stored role, or null when none was chosen yet.
     * @param ownBand the band this account wears, or null.
     * @param circleCount how many Circles the account is in, owned or joined.
     */
    fun nextStep(
        consent: ConsentRecord?,
        role: UserRole?,
        ownBand: String?,
        circleCount: Int
    ): Step = when {
        ConsentGate.needsConsent(consent) -> Step.CONSENT
        role == null -> Step.ROLE
        role == UserRole.WEARER && ownBand == null -> Step.PAIR_BAND
        role == UserRole.WEARER && circleCount == 0 -> Step.CREATE_CIRCLE
        else -> Step.DONE
    }
}
