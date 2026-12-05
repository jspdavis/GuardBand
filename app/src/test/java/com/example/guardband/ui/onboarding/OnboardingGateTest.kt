package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.UserRole
import com.example.guardband.ui.onboarding.OnboardingGate.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which step an account still owes, in the order the design needs. */
class OnboardingGateTest {

    private val consent = ConsentRecord(version = "1.5")

    private fun step(
        consent: ConsentRecord? = this.consent,
        role: UserRole? = null,
        band: String? = null,
        circles: Int = 0
    ) = OnboardingGate.nextStep(consent, role, band, circles)

    @Test
    fun `no consent comes first, whatever else is stored`() {
        assertEquals(Step.CONSENT, step(consent = null))
        assertEquals(Step.CONSENT, step(consent = null, role = UserRole.WEARER, band = "b", circles = 2))
    }

    @Test
    fun `consent but no role asks for the role`() {
        assertEquals(Step.ROLE, step())
    }

    @Test
    fun `an account from before roles meets the role screen once`() {
        // Has consent, a band and Circles from the 3 Dec build, but no role.
        assertEquals(Step.ROLE, step(band = "b", circles = 1))
    }

    @Test
    fun `a wearer with no band must pair one`() {
        assertEquals(Step.PAIR_BAND, step(role = UserRole.WEARER))
        assertEquals(Step.PAIR_BAND, step(role = UserRole.WEARER, circles = 1))
    }

    @Test
    fun `a wearer with a band and no Circle must create one`() {
        assertEquals(Step.CREATE_CIRCLE, step(role = UserRole.WEARER, band = "b"))
    }

    @Test
    fun `a wearer with a band and a Circle is done`() {
        assertEquals(Step.DONE, step(role = UserRole.WEARER, band = "b", circles = 1))
    }

    @Test
    fun `a wearer who is only a guardian elsewhere is not made to create one`() {
        // An upgraded guardian: paired a band, already in someone else's Circle.
        assertEquals(Step.DONE, step(role = UserRole.WEARER, band = "b", circles = 1))
    }

    @Test
    fun `a guardian needs neither a band nor a Circle`() {
        assertEquals(Step.DONE, step(role = UserRole.GUARDIAN))
        assertEquals(Step.DONE, step(role = UserRole.GUARDIAN, circles = 3))
    }

    @Test
    fun `role wire values round-trip, and anything else is no role`() {
        UserRole.entries.forEach { assertEquals(it, UserRole.fromWire(it.wire)) }
        assertEquals(null, UserRole.fromWire("admin"))
        assertEquals(null, UserRole.fromWire(null))
        assertEquals(listOf(UserRole.GUARDIAN, UserRole.WEARER), UserRole.entries.toList())
    }
}
