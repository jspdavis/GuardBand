package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.ui.onboarding.OnboardingGate.Step
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reads behind [OnboardingGate]: only what the answer needs, and a failure is never a step. */
class OnboardingReaderTest {

    private val uid = "u1"
    private val consent = ConsentRecord(version = "1.5")
    private val profiles = FakeUserProfileRepository()
    private val reader = OnboardingReader(profiles)

    @Test
    fun `a guardian needs no band read`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        profiles.ownBandResult = Result.failure(AuthError.Network)

        assertEquals(Result.success(Step.DONE), reader.nextStep(uid, consent))
    }

    @Test
    fun `a wearer with no band pairs one`() = runTest {
        profiles.roles[uid] = UserRole.WEARER

        assertEquals(Result.success(Step.PAIR_BAND), reader.nextStep(uid, consent))
    }

    @Test
    fun `a wearer with a band is done, with no Circle read`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"

        assertEquals(Result.success(Step.DONE), reader.nextStep(uid, consent))
    }

    @Test
    fun `every failed read is a failure`() = runTest {
        profiles.roleResult = Result.failure(AuthError.Network)
        assertTrue(reader.nextStep(uid, consent).isFailure)

        profiles.roleResult = null
        profiles.roles[uid] = UserRole.WEARER
        profiles.ownBandResult = Result.failure(AuthError.Network)
        assertTrue(reader.nextStep(uid, consent).isFailure)
    }
}
