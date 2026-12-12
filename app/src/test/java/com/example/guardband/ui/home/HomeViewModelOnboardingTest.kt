package com.example.guardband.ui.home

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Home gate's fifth check (2026-12-06): after consent, an account that
 * has not finished onboarding goes there; once open, a waiting invite link
 * is offered and the account's Circle entries are refreshed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelOnboardingTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val uid = FakeAuthRepository.DEFAULT_USER.id
    private val profiles = FakeUserProfileRepository().apply { recordedConsent[uid] = "1.9" }
    private val circles = FakeCircleRepository(currentUid = uid).apply {
        // Where the real one looks: users/{uid}/band.
        ownBand = { profiles.bands[uid] }
    }
    private val invites = FakePendingInviteStore()
    private val bandStore = FakeBandSelectionStore("band-before")
    private val circleStore = FakeCircleSelectionStore("view-before")
    private val now = 5_000_000L

    private class Opened(val vm: HomeViewModel, val events: List<HomeEvent>) {
        val gate: HomeGateState get() = vm.gate.value
    }

    private fun TestScope.open(): Opened {
        val auth = FakeAuthRepository(
            signedIn = true,
            emailVerified = true,
            providers = setOf(SignInProvider.GOOGLE)
        )
        val vm = HomeViewModel(
            auth, profiles, circles, invites, clock = { now },
            bandSelectionStore = bandStore, circleSelectionStore = circleStore
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        advanceUntilIdle()
        return Opened(vm, seen)
    }

    @Test
    fun `an account with consent but no role goes to onboarding`() = runTest {
        val opened = open()
        assertEquals(listOf(HomeEvent.RequireOnboarding), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    @Test
    fun `consent still comes before onboarding`() = runTest {
        profiles.recordedConsent.clear()
        assertEquals(listOf(HomeEvent.RequireConsent), open().events)
    }

    @Test
    fun `a wearer with no band goes to onboarding`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        assertEquals(listOf(HomeEvent.RequireOnboarding), open().events)
    }

    @Test
    fun `a wearer with a band and no Circle is let in, and gets the band's Circle`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        val opened = open()
        assertEquals(HomeGateState.OPEN, opened.gate)
        assertTrue(opened.events.none { it == HomeEvent.RequireOnboarding })
        assertEquals(1, circles.ensureCalls)
        assertEquals(listOf("bandA"), circles.circlesFlow.value.getOrThrow().map { it.id })
    }

    @Test
    fun `a Circle the gate cannot make never keeps the tabs closed`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.ensureResultOverride = Result.failure(CircleError.Network)
        val opened = open()
        assertEquals(HomeGateState.OPEN, opened.gate)
        assertTrue(opened.events.isEmpty())
        assertEquals(1, circles.ensureCalls)
    }

    @Test
    fun `a Circle already there is not made again`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        val existing = Circle(id = "bandA", ownerUid = uid, bandId = "bandA", memberCount = 3)
        circles.circlesFlow.value = Result.success(listOf(existing))
        open()
        assertEquals(listOf(existing), circles.circlesFlow.value.getOrThrow())
    }

    @Test
    fun `an account still onboarding or consenting gets no Circle from the gate`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        open()
        profiles.recordedConsent.clear()
        profiles.bands[uid] = "bandA"
        open()
        assertEquals(0, circles.ensureCalls)
    }

    @Test
    fun `a wearer with a band and a Circle is let in`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.circlesFlow.value = Result.success(listOf(Circle(id = "c1")))
        assertEquals(HomeGateState.OPEN, open().gate)
    }

    @Test
    fun `a guardian with no Circle is let in`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        val opened = open()
        assertEquals(HomeGateState.OPEN, opened.gate)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `a failed role read is a Retry, never onboarding`() = runTest {
        profiles.roleResult = Result.failure(AuthError.Network)
        val opened = open()
        assertEquals(HomeGateState.FAILED, opened.gate)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `an open gate refreshes the account's Circle entries`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        open()
        assertEquals(1, circles.refreshCalls)
    }

    @Test
    fun `a closed gate does not`() = runTest {
        open()
        assertEquals(0, circles.refreshCalls)
    }

    @Test
    fun `a waiting invite is offered once the gate opens`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        invites.save("ABCD2345", now)
        assertEquals(listOf(HomeEvent.ShowJoinCircle), open().events)
    }

    @Test
    fun `a waiting link for a Circle already guarded opens Track on it, not the join screen`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        invites.save("ABCD2345", now)
        circles.inviteCodes["ABCD2345"] = "c9" to false
        circles.circlesFlow.value = Result.success(
            listOf(Circle(id = "c9", ownerName = "Ana Cruz", ownerUid = "uid-ana", memberCount = 2, bandId = "bandB"))
        )

        val events = open().events

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowCircleOnTrack(HomeViewModel.MSG_ALREADY_MEMBER)), events)
        assertEquals("c9", circleStore.selected.value)
        assertEquals("bandB", bandStore.selected.value)
        assertEquals(null, invites.code)
    }

    @Test
    fun `a waiting link for the owner's own Circle opens Track on its own band`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        invites.save("ABCD2345", now)
        circles.inviteCodes["ABCD2345"] = "c1" to false
        circles.circlesFlow.value = Result.success(
            listOf(Circle(id = "c1", ownerName = "Jo Wearer", ownerUid = uid, memberCount = 1, bandId = "bandA"))
        )

        val events = open().events

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowCircleOnTrack(HomeViewModel.MSG_ALREADY_MEMBER)), events)
        assertEquals(CircleSelectionStore.PERSONAL_MODE_ID, circleStore.selected.value)
        assertEquals("bandA", bandStore.selected.value)
        assertEquals(null, invites.code)
    }

    @Test
    fun `a failed look-up still offers the join screen, which checks again`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        invites.save("ABCD2345", now)
        circles.alreadyJoinedOverride = Result.failure(CircleError.Network)

        assertEquals(listOf(HomeEvent.ShowJoinCircle), open().events)
        assertEquals("ABCD2345", invites.code)
        assertEquals("view-before", circleStore.selected.value)
    }

    @Test
    fun `a waiting invite is not offered to an account still onboarding`() = runTest {
        invites.save("ABCD2345", now)
        val events = open().events
        assertFalse(HomeEvent.ShowJoinCircle in events)
        // Kept for onboarding's join step, which shows it.
        assertEquals("ABCD2345", invites.code)
    }

    @Test
    fun `an invite older than a day is not offered`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        invites.save("ABCD2345", now - InviteCode.TTL_MS)
        assertTrue(open().events.isEmpty())
    }
}
