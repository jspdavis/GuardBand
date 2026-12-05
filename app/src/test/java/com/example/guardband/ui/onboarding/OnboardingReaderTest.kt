package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.data.repository.CircleError
import com.example.guardband.testing.FakeCircleRepository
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
    private val circles = FakeCircleRepository(currentUid = uid)
    private val reader = OnboardingReader(profiles, circles)

    @Test
    fun `a guardian needs neither the band nor the count read`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        profiles.ownBandResult = Result.failure(AuthError.Network)
        circles.countResult = Result.failure(CircleError.Network)

        assertEquals(Result.success(Step.DONE), reader.nextStep(uid, consent))
    }

    @Test
    fun `a wearer with no band is not asked for a count`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        circles.countResult = Result.failure(CircleError.Network)

        assertEquals(Result.success(Step.PAIR_BAND), reader.nextStep(uid, consent))
    }

    @Test
    fun `a wearer with a band and a Circle is done`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.circlesFlow.value = Result.success(listOf(Circle(id = "c1")))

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

        profiles.ownBandResult = null
        profiles.bands[uid] = "bandA"
        circles.countResult = Result.failure(CircleError.Network)
        assertTrue(reader.nextStep(uid, consent).isFailure)
    }
}
