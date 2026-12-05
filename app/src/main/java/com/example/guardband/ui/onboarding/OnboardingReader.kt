package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.ui.onboarding.OnboardingGate.Step

/**
 * Reads what [OnboardingGate] needs and asks it. Shared by the Home gate and
 * the onboarding screen, so both decide from the same reads in the same order.
 *
 * Reads only what the answer depends on: a guardian, or an account with no
 * role yet, needs no band and no Circle count; a wearer with no band needs
 * no count.
 *
 * **Three outcomes, like the consent read:** a step, or a failure. A failed
 * read is never guessed into a step, or a bad network would send a set-up
 * account back through onboarding.
 */
class OnboardingReader(
    private val profiles: UserProfileRepository,
    private val circles: CircleRepository
) {

    /** The next step for [uid], whose consent record is [consent] (already read). */
    suspend fun nextStep(uid: String, consent: ConsentRecord?): Result<Step> {
        val role = profiles.role(uid).getOrElse { return Result.failure(it) }
        val band = if (role == UserRole.WEARER) {
            profiles.ownBand(uid).getOrElse { return Result.failure(it) }
        } else {
            null
        }
        val circleCount = if (role == UserRole.WEARER && band != null) {
            circles.countMyCircles().getOrElse { return Result.failure(it) }
        } else {
            0
        }
        return Result.success(OnboardingGate.nextStep(consent, role, band, circleCount))
    }
}
