package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

/**
 * Onboarding: which panel shows, what each action writes, and where it
 * leaves. The next step always comes from the stored data ([OnboardingGate]),
 * so these tests seed the fakes and read what the screen does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val uid = FakeAuthRepository.DEFAULT_USER.id
    private val profiles = FakeUserProfileRepository().apply { recordedConsent[uid] = "1.5" }
    private val circles = FakeCircleRepository(currentUid = uid)
    private val invites = FakePendingInviteStore()
    private val bands = FakeBandRepository(emptyList()).apply {
        // What the real claim also stores, in the same write.
        onClaimed = { id ->
            profiles.bands[uid] = id
            profiles.roles[uid] = UserRole.WEARER
        }
    }

    private val now = 1_000_000L

    private class Opened(val vm: OnboardingViewModel, val events: List<OnboardingEvent>) {
        val state: OnboardingUiState get() = vm.uiState.value
        val finished: Boolean get() = OnboardingEvent.Finish in events
    }

    private fun TestScope.open(
        mode: OnboardingMode = OnboardingMode.GATE,
        signedIn: Boolean = true,
        mockBand: MockBandSource? = null,
        settle: Boolean = true
    ): Opened {
        val vm = OnboardingViewModel(
            mode = mode,
            authRepository = FakeAuthRepository(signedIn = signedIn),
            userProfileRepository = profiles,
            bandRepository = bands,
            circleRepository = circles,
            pendingInvites = invites,
            mockBand = mockBand,
            clock = { now }
        )
        val seen = mutableListOf<OnboardingEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        if (settle) advanceUntilIdle() else runCurrent()
        return Opened(vm, seen)
    }

    private fun aCircle(id: String = "c1") =
        Circle(id = id, name = "Family", ownerUid = uid, createdAt = 1L, memberCount = 1, bandId = "bandA")

    // ── Where it starts ──────────────────────────────────────────────────────

    @Test
    fun `an account with no role starts on the role choice`() = runTest {
        assertEquals(OnboardingScreen.ROLE, open().state.screen)
    }

    @Test
    fun `a wearer with no band starts on the pair step`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        assertEquals(OnboardingScreen.PAIR_BAND, open().state.screen)
    }

    @Test
    fun `a wearer with a band and no Circle starts on create`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        assertEquals(OnboardingScreen.CREATE_CIRCLE, open().state.screen)
    }

    @Test
    fun `an account already set up leaves at once`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        assertTrue(open().finished)
    }

    @Test
    fun `no consent leaves too, for the Home gate to ask`() = runTest {
        profiles.recordedConsent.clear()
        profiles.roles[uid] = UserRole.WEARER
        assertTrue(open().finished)
    }

    @Test
    fun `no session leaves`() = runTest {
        assertTrue(open(signedIn = false).finished)
    }

    @Test
    fun `a failed read is a retry, never a step`() = runTest {
        profiles.roleResult = Result.failure(AuthError.Network)
        val opened = open()
        assertEquals(OnboardingScreen.FAILED, opened.state.screen)
        assertFalse(opened.finished)

        profiles.roleResult = null
        opened.vm.onRetryClicked()
        advanceUntilIdle()
        assertEquals(OnboardingScreen.ROLE, opened.state.screen)
    }

    @Test
    fun `a read that never answers times out into the retry`() = runTest {
        profiles.readsHeldUntil = CompletableDeferred()
        val opened = open(settle = false)
        assertEquals(OnboardingScreen.CHECKING, opened.state.screen)

        advanceTimeBy(OnboardingViewModel.READ_TIMEOUT_MS + 1)
        assertEquals(OnboardingScreen.FAILED, opened.state.screen)
    }

    @Test
    fun `the pair mode starts on the pair step without reading`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        val opened = open(mode = OnboardingMode.PAIR)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
        assertFalse(opened.finished)
    }

    @Test
    fun `the join mode starts on the join step with the waiting code`() = runTest {
        invites.save("ABCD2345", now)
        val opened = open(mode = OnboardingMode.JOIN)
        assertEquals(OnboardingScreen.JOIN, opened.state.screen)
        assertEquals("ABCD-2345", opened.state.joinCode)
    }

    @Test
    fun `a waiting code older than a day is not offered`() = runTest {
        invites.save("ABCD2345", now - InviteCode.TTL_MS)
        assertEquals("", open(mode = OnboardingMode.JOIN).state.joinCode)
    }

    // ── Role ─────────────────────────────────────────────────────────────────

    @Test
    fun `choosing wearer stores the role and goes to pairing`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.WEARER)
        advanceUntilIdle()

        assertEquals(UserRole.WEARER, profiles.roles[uid])
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
    }

    @Test
    fun `choosing guardian stores the role and offers a join`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()

        assertEquals(UserRole.GUARDIAN, profiles.roles[uid])
        assertEquals(OnboardingScreen.JOIN, opened.state.screen)
    }

    @Test
    fun `a role that does not save stays on the choice with a message`() = runTest {
        profiles.saveRoleResult = Result.failure(AuthError.Network)
        val opened = open()
        opened.vm.onRoleChosen(UserRole.WEARER)
        advanceUntilIdle()

        assertEquals(OnboardingScreen.ROLE, opened.state.screen)
        assertEquals(OnboardingViewModel.MSG_NO_CONNECTION, opened.state.errorMessage)
        assertFalse(opened.state.isBusy)
    }

    @Test
    fun `Back from pairing and joining returns to the role choice`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.WEARER)
        advanceUntilIdle()
        assertTrue(opened.vm.onBack())
        assertEquals(OnboardingScreen.ROLE, opened.state.screen)

        opened.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()
        assertTrue(opened.vm.onBack())
        assertEquals(OnboardingScreen.ROLE, opened.state.screen)
    }

    @Test
    fun `Back on the role choice is not handled, so the screen closes`() = runTest {
        assertFalse(open().vm.onBack())
    }

    @Test
    fun `Back in the pair mode closes rather than offering a role`() = runTest {
        assertFalse(open(mode = OnboardingMode.PAIR).vm.onBack())
    }

    // ── Pair ─────────────────────────────────────────────────────────────────

    @Test
    fun `pairing a typed id claims it and moves on to the Circle`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandIdChanged("  BandAbc123  ")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertEquals(listOf("BandAbc123"), bands.claimed)
        assertEquals(OnboardingScreen.CREATE_CIRCLE, opened.state.screen)
    }

    @Test
    fun `an id that cannot be a band id is refused before any write`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandIdChanged("no spaces/allowed")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertTrue(bands.claimed.isEmpty())
        assertEquals(OnboardingViewModel.MSG_BAND_ID_INVALID, opened.state.errorMessage)
    }

    @Test
    fun `a band someone else owns is worded as taken`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.claimResult = Result.failure(BandError.AlreadyClaimed)
        val opened = open()
        opened.vm.onBandIdChanged("BandAbc123")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_BAND_TAKEN, opened.state.errorMessage)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
    }

    @Test
    fun `the retired demo band is worded as not available`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.claimResult = Result.failure(BandError.NotAvailable)
        val opened = open()
        opened.vm.onBandIdChanged("guardband-001")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_BAND_NOT_AVAILABLE, opened.state.errorMessage)
    }

    @Test
    fun `an upgraded guardian already in a Circle is done after pairing`() = runTest {
        profiles.roles[uid] = UserRole.GUARDIAN
        circles.circlesFlow.value = Result.success(listOf(aCircle()))
        val opened = open(mode = OnboardingMode.PAIR)
        opened.vm.onBandIdChanged("BandAbc123")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertTrue(opened.finished)
    }

    @Test
    fun `the mock band button is offered only when there is a mock band`() = runTest {
        assertFalse(open().state.isMockBandAvailable)
        assertTrue(open(mockBand = fixedMockBand("MockUid123")).state.isMockBandAvailable)
    }

    @Test
    fun `the mock band's own id is what gets claimed`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open(mockBand = fixedMockBand("MockUid123"))
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(listOf("MockUid123"), bands.claimed)
        assertEquals("MockUid123", opened.state.bandIdText)
        assertEquals(OnboardingScreen.CREATE_CIRCLE, opened.state.screen)
    }

    @Test
    fun `a mock band that cannot sign in claims nothing`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val failing = object : MockBandSource {
            override suspend fun bandId(): Result<String> = Result.failure(IOException("off"))
        }
        val opened = open(mockBand = failing)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertTrue(bands.claimed.isEmpty())
        assertEquals(OnboardingViewModel.MSG_MOCK_BAND_FAILED, opened.state.errorMessage)
    }

    // ── Create and invite ────────────────────────────────────────────────────

    @Test
    fun `creating a Circle makes its invite and shows the code`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = open()
        opened.vm.onCircleNameChanged("Family")
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()

        assertEquals(listOf("Family"), circles.createdNames)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertEquals("ABCD2345", opened.state.inviteCode)
        assertEquals("ABCD-2345", opened.state.inviteCodeDisplay)
    }

    @Test
    fun `the default name is offered`() = runTest {
        assertEquals(Circle.DEFAULT_NAME, open().state.circleName)
    }

    @Test
    fun `a Circle whose invite fails stays made, with Try again`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.regenerateResult = Result.failure(CircleError.Network)
        val opened = open()
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertNull(opened.state.inviteCode)
        assertEquals(OnboardingViewModel.MSG_INVITE_FAILED, opened.state.errorMessage)

        circles.regenerateResult = Result.success("ABCD2345")
        opened.vm.onRetryInviteClicked()
        advanceUntilIdle()
        assertEquals("ABCD2345", opened.state.inviteCode)
        assertEquals(1, circles.createdNames.size)
    }

    @Test
    fun `an invite with no server time asks the user to check the phone's clock`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.regenerateResult = Result.failure(CircleError.ClockUnavailable)
        val opened = open()
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertNull(opened.state.inviteCode)
        assertEquals(OnboardingViewModel.MSG_CHECK_CLOCK, opened.state.errorMessage)
        assertTrue(opened.state.errorMessage!!.contains("Check your phone's date and time"))
    }

    @Test
    fun `a bad name is worded and nothing moves on`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        val opened = open()
        opened.vm.onCircleNameChanged("   ")
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.CREATE_CIRCLE, opened.state.screen)
        assertEquals(OnboardingViewModel.MSG_CIRCLE_NAME_INVALID, opened.state.errorMessage)
    }

    @Test
    fun `sharing sends the link and the readable code`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = open()
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()
        opened.vm.onShareInviteClicked()

        val share = opened.events.filterIsInstance<OnboardingEvent.ShareInvite>().single()
        assertTrue(share.text.contains("/join?c=ABCD2345"))
        assertTrue(share.text.contains("ABCD-2345"))
    }

    @Test
    fun `Done on the invite leaves`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        val opened = open()
        opened.vm.onCreateCircleClicked()
        advanceUntilIdle()
        opened.vm.onInviteDoneClicked()

        assertTrue(opened.finished)
    }

    // ── Join ─────────────────────────────────────────────────────────────────

    @Test
    fun `joining with a typed code joins, clears the waiting link and leaves`() = runTest {
        invites.save("ZZZZ2222", now)
        circles.inviteCodes["ABCD2345"] = "c9" to false
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("abcd-2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertEquals(listOf("ABCD2345"), circles.joinedCodes)
        assertNull(invites.code)
        assertTrue(opened.finished)
    }

    @Test
    fun `a code of the wrong shape is refused before any read`() = runTest {
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABC123")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertTrue(circles.joinedCodes.isEmpty())
        assertEquals(OnboardingViewModel.MSG_CODE_FORMAT, opened.state.errorMessage)
    }

    @Test
    fun `an expired code is worded and the waiting link dropped`() = runTest {
        invites.save("ABCD2345", now)
        circles.inviteCodes["ABCD2345"] = "c9" to true
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_CODE_EXPIRED, opened.state.errorMessage)
        assertNull(invites.code)
        assertFalse(opened.finished)
    }

    @Test
    fun `a full Circle is worded and the screen stays`() = runTest {
        circles.joinResultOverride = Result.failure(CircleError.CircleFull)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_CIRCLE_FULL, opened.state.errorMessage)
        assertFalse(opened.finished)
    }

    @Test
    fun `already a member is not an error, it says so and leaves`() = runTest {
        circles.joinResultOverride = Result.failure(CircleError.AlreadyMember)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertTrue(opened.finished)
        assertTrue(OnboardingEvent.ShowMessage(OnboardingViewModel.MSG_ALREADY_MEMBER) in opened.events)
    }

    @Test
    fun `Not now drops the waiting link and leaves`() = runTest {
        invites.save("ABCD2345", now)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onSkipJoinClicked()

        assertNull(invites.code)
        assertTrue(opened.finished)
    }

    private fun fixedMockBand(id: String) = object : MockBandSource {
        override suspend fun bandId(): Result<String> = Result.success(id)
    }
}
