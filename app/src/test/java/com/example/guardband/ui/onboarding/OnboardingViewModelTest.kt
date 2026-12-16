package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.ContactError
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.OwnCircle
import com.example.guardband.testing.FakeAlertNotificationPrefs
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeContactPromptPrefs
import com.example.guardband.testing.FakeContactRepository
import com.example.guardband.testing.FakeMockBandSource
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakePhoneRepository
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.contacts.AddBlock
import com.example.guardband.ui.contacts.ContactsViewModel
import com.example.guardband.ui.notifications.AlertOffer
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
    private val profiles = FakeUserProfileRepository().apply { recordedConsent[uid] = "1.9" }
    private val circles = FakeCircleRepository(currentUid = uid)
    private val invites = FakePendingInviteStore()
    private val contacts = FakeContactRepository()
    private val prompt = FakeContactPromptPrefs()
    private val phones = FakePhoneRepository()

    /**
     * On and allowed by default, so the alert-notifications offer stays out
     * of every test but its own, which turn it off.
     */
    private val alertPrefs = FakeAlertNotificationPrefs(watchEnabled = true)
    private var notificationsAllowed = true
    private val bands = FakeBandRepository(emptyList()).apply {
        // What the real claim also stores, in the same write.
        onClaimed = { id ->
            profiles.bands[uid] = id
            profiles.roles[uid] = UserRole.WEARER
        }
    }

    init {
        // The fake Circle repository finds the worn band where the real one does.
        circles.ownBand = { BandSelection.ownBandOf(bands.bands.value) }
    }

    private val now = 1_000_000L

    private class Opened(val vm: OnboardingViewModel, val events: List<OnboardingEvent>) {
        val state: OnboardingUiState get() = vm.uiState.value
        val finished: Boolean get() = OnboardingEvent.Finish in events

        /** Every message the screen was told to show, Toast or Snackbar. */
        fun messages(): List<OnboardingEvent> =
            events.filter { it is OnboardingEvent.ShowMessage || it is OnboardingEvent.ShowBriefMessage }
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
            contactRepository = contacts,
            contactPrompt = prompt,
            phoneRepository = phones,
            alertPrefs = alertPrefs,
            notificationsAllowed = { notificationsAllowed },
            clock = { now }
        )
        val seen = mutableListOf<OnboardingEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        if (settle) advanceUntilIdle() else runCurrent()
        return Opened(vm, seen)
    }

    private fun aCircle(id: String = "c1") =
        Circle(id = id, ownerName = "Jo Wearer", ownerUid = uid, createdAt = 1L, memberCount = 1, bandId = "bandA")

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
    fun `a wearer with a band and no Circle is done, never sent to create one`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        val opened = open()
        assertTrue(opened.finished)
        assertEquals(0, circles.ensureCalls)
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
    fun `choosing wearer stores the role, asks for the number, then goes to pairing`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.WEARER)
        advanceUntilIdle()

        assertEquals(UserRole.WEARER, profiles.roles[uid])
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        opened.vm.onPhoneSkipClicked()
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
    }

    @Test
    fun `choosing guardian stores the role, asks for the number, then offers a join`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()

        assertEquals(UserRole.GUARDIAN, profiles.roles[uid])
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        opened.vm.onPhoneSkipClicked()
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
    fun `Back from pairing and joining returns to the phone step, and from there to the role choice`() = runTest {
        val opened = open()
        opened.vm.onRoleChosen(UserRole.WEARER)
        advanceUntilIdle()
        opened.vm.onPhoneSkipClicked()
        assertTrue(opened.vm.onBack())
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        assertTrue(opened.vm.onBack())
        assertEquals(OnboardingScreen.ROLE, opened.state.screen)

        opened.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()
        opened.vm.onPhoneSkipClicked()
        assertTrue(opened.vm.onBack())
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
    }

    @Test
    fun `Back from pairing goes to the role choice when the gate resumed there`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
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
    fun `pairing a typed id claims it and offers its Circle's invite`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandIdChanged("  BandAbc123  ")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertEquals(listOf("BandAbc123"), bands.claimed)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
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

    // ── Scanning the band's QR code (2026-12-16) ─────────────────────────────

    @Test
    fun `Scan asks the screen to open the scanner and clears an old error`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onPairClicked()
        opened.vm.onScanBandClicked()

        assertTrue(OnboardingEvent.LaunchBandScanner in opened.events)
        assertNull(opened.state.errorMessage)
    }

    @Test
    fun `a scanned band code fills the field and pairs that band`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandScanned(BandQrScanResult.Scanned("GB:aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"))
        advanceUntilIdle()

        assertEquals("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t", opened.state.bandIdText)
        assertEquals(listOf("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"), bands.claimed)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
    }

    @Test
    fun `a code that is not a band's is refused before any write`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandScanned(BandQrScanResult.Scanned("https://example.com"))
        opened.vm.onBandScanned(BandQrScanResult.Scanned("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"))
        advanceUntilIdle()

        assertTrue(bands.claimed.isEmpty())
        assertEquals(OnboardingViewModel.MSG_SCAN_NOT_A_BAND, opened.state.errorMessage)
        assertEquals("", opened.state.bandIdText)
    }

    @Test
    fun `closing the scanner says nothing and pairs nothing`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandScanned(BandQrScanResult.Cancelled)
        advanceUntilIdle()

        assertTrue(bands.claimed.isEmpty())
        assertNull(opened.state.errorMessage)
        assertFalse(opened.state.isBusy)
    }

    @Test
    fun `a refused camera says to allow it or type the id`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandScanned(BandQrScanResult.NoCameraPermission)

        assertEquals(OnboardingViewModel.MSG_SCAN_NO_CAMERA, opened.state.errorMessage)
        assertTrue(bands.claimed.isEmpty())
    }

    @Test
    fun `a scanned band other than the worn one asks before replacing it`() = runTest {
        val opened = wearingBandA()
        opened.vm.onBandScanned(BandQrScanResult.Scanned("GB:bandB"))
        advanceUntilIdle()

        assertTrue(opened.state.confirmReplaceBand)
        assertTrue(bands.claimed.isEmpty())

        opened.vm.onReplaceBandConfirmed()
        advanceUntilIdle()

        assertEquals(listOf("bandB"), bands.claimed)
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
    fun `pairing from the Device tab ends at the tabs and makes no Circle, even with none`() = runTest {
        // The two-phone test's path: removed from A's Circle, B pairs its own band.
        profiles.roles[uid] = UserRole.GUARDIAN
        val opened = open(mode = OnboardingMode.PAIR)
        opened.vm.onBandIdChanged("BandAbc123")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertTrue(opened.finished)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
        assertEquals(0, circles.ensureCalls)
        assertTrue(OnboardingEvent.ShowMessage(OnboardingViewModel.MSG_PAIRED) in opened.events)
    }

    // ── The debug mock band ──────────────────────────────────────────────────

    @Test
    fun `the mock band buttons are offered only when there is a mock band`() = runTest {
        assertFalse(open().state.isMockBandAvailable)
        assertTrue(open(mockBand = FakeMockBandSource()).state.isMockBandAvailable)
    }

    @Test
    fun `the mock band's own id is what gets claimed`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val mock = FakeMockBandSource("MockUid123")
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(listOf("MockUid123"), bands.claimed)
        assertEquals("MockUid123", opened.state.bandIdText)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertEquals(0, mock.newBandIdCalls)
    }

    @Test
    fun `a mock identity Firebase no longer knows is replaced, and pairing goes on without a word`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val mock = FakeMockBandSource("MockUid123").apply { signInFailures += MockBandError.IdentityGone }
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, mock.newBandIdCalls)
        assertEquals(listOf("NewMockUid1"), bands.claimed)
        assertEquals("NewMockUid1", profiles.bands[uid])
        assertEquals("NewMockUid1", opened.state.bandIdText)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertNull(opened.state.errorMessage)
        assertTrue(opened.messages().isEmpty())
    }

    @Test
    fun `when the new identity fails too, one brief message and no second try`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val mock = FakeMockBandSource().apply {
            signInFailures += MockBandError.IdentityGone
            newIdFailures += MockBandError.Unavailable
            newIdFailures += MockBandError.Unavailable
        }
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, mock.bandIdCalls)
        assertEquals(1, mock.newBandIdCalls)
        assertTrue(bands.claimed.isEmpty())
        assertEquals(listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)), opened.messages())
        // Nothing stays on the screen, and it can be tapped again.
        assertNull(opened.state.errorMessage)
        assertFalse(opened.state.isBusy)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
    }

    @Test
    fun `other sign-in failures keep the stored identity and say so briefly`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        // Offline, Anonymous sign-in turned off, a disabled identity: all Unavailable.
        val mock = FakeMockBandSource("MockUid123").apply { signInFailures += MockBandError.Unavailable }
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(0, mock.newBandIdCalls)
        assertEquals("MockUid123", mock.storedId)
        assertTrue(bands.claimed.isEmpty())
        assertEquals(listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)), opened.messages())
        assertNull(opened.state.errorMessage)
    }

    @Test
    fun `an id another account owns is never taken, one silent retry with a new identity instead`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.ownedByOthers["MockUid123"] = "someone-else"
        val mock = FakeMockBandSource("MockUid123")
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(listOf("MockUid123", "NewMockUid1"), bands.claimed)
        assertEquals("someone-else", bands.ownedByOthers["MockUid123"])
        assertEquals("NewMockUid1", profiles.bands[uid])
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        assertNull(opened.state.errorMessage)
        assertTrue(opened.messages().isEmpty())
    }

    @Test
    fun `when the new id is taken as well, one brief message and no third claim`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.ownedByOthers["MockUid123"] = "someone-else"
        bands.ownedByOthers["NewMockUid1"] = "another-one"
        val mock = FakeMockBandSource("MockUid123")
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(listOf("MockUid123", "NewMockUid1"), bands.claimed)
        assertEquals(1, mock.newBandIdCalls)
        assertNull(profiles.bands[uid])
        assertEquals(listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)), opened.messages())
        assertNull(opened.state.errorMessage)
    }

    @Test
    fun `a replaced identity whose id is taken is not replaced a second time`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.ownedByOthers["NewMockUid1"] = "someone-else"
        val mock = FakeMockBandSource().apply { signInFailures += MockBandError.IdentityGone }
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, mock.newBandIdCalls)
        assertEquals(listOf("NewMockUid1"), bands.claimed)
        assertEquals(listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)), opened.messages())
    }

    @Test
    fun `a claim the rules refuse is worded as for a typed id`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        bands.claimResult = Result.failure(BandError.PermissionDenied)
        val mock = FakeMockBandSource()
        val opened = open(mockBand = mock)
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(0, mock.newBandIdCalls)
        assertEquals(OnboardingViewModel.MSG_BAND_REFUSED, opened.state.errorMessage)
        assertTrue(opened.messages().isEmpty())
    }

    @Test
    fun `Reset mock band makes a new identity with a different id, and pairs nothing`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val mock = FakeMockBandSource("MockUid123")
        val opened = open(mockBand = mock)
        opened.vm.onResetMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, mock.newBandIdCalls)
        assertEquals("NewMockUid1", opened.state.bandIdText)
        assertTrue(opened.state.bandIdText != "MockUid123")
        assertTrue(bands.claimed.isEmpty())
        assertFalse(opened.state.isBusy)
        assertTrue(opened.messages().isEmpty())

        // The next "Use this phone's mock band" pairs the new one.
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()
        assertEquals(listOf("NewMockUid1"), bands.claimed)
    }

    @Test
    fun `a Reset that cannot sign in says so briefly`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val mock = FakeMockBandSource().apply { newIdFailures += MockBandError.Unavailable }
        val opened = open(mockBand = mock)
        opened.vm.onResetMockBandClicked()
        advanceUntilIdle()

        assertEquals(listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)), opened.messages())
        assertNull(opened.state.errorMessage)
        assertFalse(opened.state.isBusy)
    }

    @Test
    fun `the Mock Sender link and Reset do nothing without a mock band`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val without = open()
        without.vm.onOpenMockSenderClicked()
        without.vm.onResetMockBandClicked()
        advanceUntilIdle()
        assertTrue(OnboardingEvent.OpenMockSender !in without.events)
        assertFalse(without.state.isBusy)

        val with = open(mockBand = FakeMockBandSource())
        with.vm.onOpenMockSenderClicked()
        assertTrue(OnboardingEvent.OpenMockSender in with.events)
    }

    // ── The band's Circle and its invite (2026-12-10) ─────────────────────────

    /** A wearer who just paired, in the gate mode: the optional invite step. */
    private fun TestScope.atInvite(): Opened {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandIdChanged("bandA")
        opened.vm.onPairClicked()
        advanceUntilIdle()
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
        return opened
    }

    @Test
    fun `pairing shows the invite step with no code until Create invite is tapped`() = runTest {
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = atInvite()

        assertNull(opened.state.inviteCode)
        assertNull(opened.state.errorMessage)
        assertEquals(0, circles.ensureCalls)

        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()

        assertEquals(1, circles.ensureCalls)
        assertEquals(listOf("bandA"), circles.circlesFlow.value.getOrThrow().map { it.id })
        assertEquals("ABCD2345", opened.state.inviteCode)
        assertEquals("ABCD-2345", opened.state.inviteCodeDisplay)
    }

    @Test
    fun `Skip on the invite step makes no code and goes on to contacts`() = runTest {
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = atInvite()

        opened.vm.onInviteDoneClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.CONTACTS, opened.state.screen)
        assertNull(opened.state.inviteCode)
        assertEquals(0, circles.ensureCalls)
        assertEquals(0, circles.regenerateCalls)
    }

    @Test
    fun `a Circle the claim already made is not made again`() = runTest {
        circles.regenerateResult = Result.success("ABCD2345")
        circles.ownBand = { "bandA" }
        circles.ensureOwnCircle()
        val opened = atInvite()
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()

        assertEquals(1, circles.circlesFlow.value.getOrThrow().size)
        assertEquals("ABCD2345", opened.state.inviteCode)
    }

    @Test
    fun `a Circle that cannot be made says so with Try again, and Skip still goes on`() = runTest {
        circles.ensureResultOverride = Result.failure(CircleError.Network)
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = atInvite()
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()

        assertNull(opened.state.inviteCode)
        assertEquals(OnboardingViewModel.MSG_INVITE_FAILED, opened.state.errorMessage)

        circles.ensureResultOverride = null
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()
        assertEquals("ABCD2345", opened.state.inviteCode)

        opened.vm.onInviteDoneClicked()
        assertEquals(OnboardingScreen.CONTACTS, opened.state.screen)
    }

    @Test
    fun `an invite that fails keeps the Circle, with Try again`() = runTest {
        circles.regenerateResult = Result.failure(CircleError.Network)
        val opened = atInvite()
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()

        assertNull(opened.state.inviteCode)
        assertEquals(OnboardingViewModel.MSG_INVITE_FAILED, opened.state.errorMessage)

        circles.regenerateResult = Result.success("ABCD2345")
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()
        assertEquals("ABCD2345", opened.state.inviteCode)
        assertEquals(1, circles.circlesFlow.value.getOrThrow().size)
    }

    @Test
    fun `an invite with no server time asks the user to check the phone's clock`() = runTest {
        circles.regenerateResult = Result.failure(CircleError.ClockUnavailable)
        val opened = atInvite()
        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()

        assertNull(opened.state.inviteCode)
        assertEquals(OnboardingViewModel.MSG_CHECK_CLOCK, opened.state.errorMessage)
        assertTrue(opened.state.errorMessage!!.contains("Check your phone's date and time"))
    }

    @Test
    fun `sharing sends the link and the readable code`() = runTest {
        circles.regenerateResult = Result.success("ABCD2345")
        val opened = atInvite()
        opened.vm.onShareInviteClicked()
        assertTrue(opened.events.none { it is OnboardingEvent.ShareInvite })

        opened.vm.onCreateInviteClicked()
        advanceUntilIdle()
        opened.vm.onShareInviteClicked()

        val share = opened.events.filterIsInstance<OnboardingEvent.ShareInvite>().single()
        assertTrue(share.text.contains("/join?c=ABCD2345"))
        assertTrue(share.text.contains("ABCD-2345"))
    }

    @Test
    fun `Done on the invite leads a wearer to the optional contacts step`() = runTest {
        val opened = atInvite()
        opened.vm.onInviteDoneClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.CONTACTS, opened.state.screen)
        assertFalse(opened.finished)
        assertTrue(opened.state.contactsButtonSkips)
    }

    // ── Replacing the worn band (2026-12-10) ─────────────────────────────────

    /** A wearer of bandA on the Device tab's pair step. */
    private fun TestScope.wearingBandA(mockBand: MockBandSource? = null): Opened {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        bands.bands.value = listOf(FakeBandRepository.wearer("bandA"))
        return open(mode = OnboardingMode.PAIR, mockBand = mockBand)
    }

    @Test
    fun `pairing another band asks first and claims nothing until accepted`() = runTest {
        val opened = wearingBandA()
        opened.vm.onBandIdChanged("bandB")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertTrue(opened.state.confirmReplaceBand)
        assertFalse(opened.state.isBusy)
        assertTrue(bands.claimed.isEmpty())

        opened.vm.onReplaceBandConfirmed()
        advanceUntilIdle()
        // The dismissal that follows a confirm changes nothing.
        opened.vm.onReplaceBandDismissed()

        assertFalse(opened.state.confirmReplaceBand)
        assertEquals(listOf("bandB"), bands.claimed)
        assertTrue(opened.finished)
    }

    @Test
    fun `cancelling the replace pairs nothing`() = runTest {
        val opened = wearingBandA()
        opened.vm.onBandIdChanged("bandB")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        opened.vm.onReplaceBandDismissed()
        opened.vm.onReplaceBandConfirmed()
        advanceUntilIdle()

        assertFalse(opened.state.confirmReplaceBand)
        assertFalse(opened.state.isBusy)
        assertTrue(bands.claimed.isEmpty())
        assertFalse(opened.finished)
    }

    @Test
    fun `pairing the band already worn again asks nothing`() = runTest {
        val opened = wearingBandA()
        opened.vm.onBandIdChanged("bandA")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertFalse(opened.state.confirmReplaceBand)
        assertEquals(listOf("bandA"), bands.claimed)
    }

    @Test
    fun `a first band asks nothing`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        val opened = open(mode = OnboardingMode.PAIR)
        opened.vm.onBandIdChanged("bandB")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertFalse(opened.state.confirmReplaceBand)
        assertEquals(listOf("bandB"), bands.claimed)
    }

    @Test
    fun `a different mock band asks first too, then pairs it`() = runTest {
        val opened = wearingBandA(mockBand = FakeMockBandSource("MockUid123"))
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertTrue(opened.state.confirmReplaceBand)
        assertTrue(bands.claimed.isEmpty())

        opened.vm.onReplaceBandConfirmed()
        advanceUntilIdle()
        assertEquals(listOf("MockUid123"), bands.claimed)
    }

    @Test
    fun `the worn mock band paired again asks nothing`() = runTest {
        val opened = wearingBandA(mockBand = FakeMockBandSource("bandA"))
        opened.vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertFalse(opened.state.confirmReplaceBand)
        assertEquals(listOf("bandA"), bands.claimed)
    }

    // ── Emergency contacts (optional) ────────────────────────────────────────

    private fun TestScope.atContacts(): Opened =
        atInvite().also {
            it.vm.onInviteDoneClicked()
            advanceUntilIdle()
        }

    @Test
    fun `Skip with no contacts goes on to You're all set, then Track, with no error`() = runTest {
        val opened = atContacts()
        assertTrue(opened.state.contactsButtonSkips)

        opened.vm.onContactsDoneClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.DONE, opened.state.screen)
        assertFalse(opened.finished)
        assertTrue(contacts.added.isEmpty())
        assertNull(opened.state.errorMessage)
        assertTrue(opened.messages().isEmpty())

        opened.vm.onAllSetContinueClicked()
        assertTrue(opened.finished)
    }

    @Test
    fun `Continue with a contact goes on to You're all set too`() = runTest {
        val opened = atContacts()
        opened.vm.onContactSubmitted("Ana", "09171234567")
        advanceUntilIdle()
        assertFalse(opened.state.contactsButtonSkips)

        opened.vm.onContactsDoneClicked()

        assertEquals(OnboardingScreen.DONE, opened.state.screen)
        assertFalse(opened.finished)
    }

    @Test
    fun `Back on You're all set leaves as Continue does`() = runTest {
        val opened = atContacts()
        opened.vm.onContactsDoneClicked()

        assertTrue(opened.vm.onBack())
        assertTrue(opened.finished)
    }

    @Test
    fun `You're all set's Continue does nothing on any other step`() = runTest {
        val opened = atContacts()

        opened.vm.onAllSetContinueClicked()

        assertFalse(opened.finished)
        assertEquals(OnboardingScreen.CONTACTS, opened.state.screen)
    }

    @Test
    fun `a guardian's setup ends on You're all set too, joined or not`() = runTest {
        val skipped = open()
        skipped.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()
        skipped.vm.onPhoneSkipClicked()
        skipped.vm.onSkipJoinClicked()
        assertEquals(OnboardingScreen.DONE, skipped.state.screen)
        assertFalse(skipped.finished)

        circles.inviteCodes["ABCD2345"] = "c9" to false
        // A fresh account again: the first half stored its role.
        profiles.roles.remove(uid)
        val joined = open()
        assertEquals(OnboardingScreen.ROLE, joined.state.screen)
        joined.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()
        joined.vm.onPhoneSkipClicked()
        joined.vm.onJoinCodeChanged("ABCD2345")
        joined.vm.onJoinClicked()
        advanceUntilIdle()
        assertEquals(OnboardingScreen.DONE, joined.state.screen)
        assertFalse(joined.finished)
    }

    @Test
    fun `the back arrow shows only where Back stays in the flow or returns to the tabs`() {
        val gate = OnboardingMode.GATE
        val shownInGate = OnboardingScreen.entries.filter { OnboardingBackArrow.shown(gate, it) }
        assertEquals(
            listOf(OnboardingScreen.PHONE, OnboardingScreen.PAIR_BAND, OnboardingScreen.JOIN),
            shownInGate
        )
        assertTrue(OnboardingBackArrow.shown(OnboardingMode.PAIR, OnboardingScreen.PAIR_BAND))
        assertTrue(OnboardingBackArrow.shown(OnboardingMode.JOIN, OnboardingScreen.JOIN))
        for (mode in OnboardingMode.entries) {
            assertFalse(OnboardingBackArrow.shown(mode, OnboardingScreen.CHECKING))
            assertFalse(OnboardingBackArrow.shown(mode, OnboardingScreen.FAILED))
            assertFalse(OnboardingBackArrow.shown(mode, OnboardingScreen.DONE))
        }
    }

    @Test
    fun `adding one turns Skip for now into Continue, and removing it turns it back`() = runTest {
        val opened = atContacts()
        assertTrue(opened.state.contactsButtonSkips)

        opened.vm.onContactSubmitted("Ana", "09171234567")
        advanceUntilIdle()
        assertFalse(opened.state.contactsButtonSkips)
        assertEquals(listOf("Ana"), opened.state.contacts.map { it.name })

        opened.vm.onContactSubmitted("Ben", "09181234567")
        advanceUntilIdle()
        assertEquals(2, opened.state.contacts.size)

        for (contact in opened.state.contacts.toList()) opened.vm.onRemoveContactConfirmed(contact.id).also { advanceUntilIdle() }
        assertTrue(opened.state.contacts.isEmpty())
        assertTrue(opened.state.contactsButtonSkips)
        assertFalse(opened.state.isBusy)
    }

    @Test
    fun `a contact goes to the repository as typed, through the Safety tab's checks`() = runTest {
        val opened = atContacts()

        opened.vm.onContactSubmitted("Ana", "0917 123 4567")
        advanceUntilIdle()
        assertEquals("0917 123 4567", contacts.added.single().phone)

        opened.vm.onContactSubmitted("Ben", "12")
        advanceUntilIdle()
        assertEquals(1, contacts.added.size)
        assertEquals(
            listOf(OnboardingEvent.ShowBriefMessage(ContactsViewModel.MSG_PHONE_INVALID)),
            opened.messages()
        )
    }

    @Test
    fun `Type a number opens the shared editor, Pick from contacts the picker`() = runTest {
        val opened = atContacts()
        opened.vm.onTypeContactClicked()
        opened.vm.onPickContactClicked()

        assertTrue(OnboardingEvent.ShowContactEditor(null) in opened.events)
        assertTrue(OnboardingEvent.LaunchContactPicker in opened.events)
    }

    @Test
    fun `a picked contact prefills the editor with its stored form`() = runTest {
        val opened = atContacts()

        opened.vm.onContactPicked("Ana Cruz", "+63 917 123 4567")
        opened.vm.onContactPicked("Ben", null)

        assertTrue(
            OnboardingEvent.ShowContactEditor(EmergencyContact(name = "Ana Cruz", phone = "+639171234567")) in opened.events
        )
        assertEquals(
            listOf(OnboardingEvent.ShowBriefMessage(ContactsViewModel.MSG_PICKED_NO_NUMBER)),
            opened.messages()
        )
    }

    @Test
    fun `at three contacts the step adds no more, and says why`() = runTest {
        val opened = atContacts()
        opened.vm.onContactSubmitted("Ana", "09171234561")
        advanceUntilIdle()
        opened.vm.onContactSubmitted("Ben", "09171234562")
        advanceUntilIdle()
        opened.vm.onContactSubmitted("Cal", "09171234563")
        advanceUntilIdle()
        assertEquals(AddBlock.Full, opened.state.contactsAddBlock)

        opened.vm.onTypeContactClicked()
        opened.vm.onPickContactClicked()
        opened.vm.onContactSubmitted("Dee", "09171234564")
        advanceUntilIdle()

        assertEquals(3, contacts.stored.size)
        assertTrue(opened.events.none { it is OnboardingEvent.ShowContactEditor || it == OnboardingEvent.LaunchContactPicker })
        assertEquals(
            List(3) { OnboardingEvent.ShowBriefMessage(ContactsViewModel.MSG_CONTACTS_FULL) },
            opened.messages()
        )
    }

    @Test
    fun `a failed save says so briefly and keeps the step`() = runTest {
        contacts.addResult = Result.failure(ContactError.Network)
        val opened = atContacts()

        opened.vm.onContactSubmitted("Ana", "09171234567")
        advanceUntilIdle()

        assertEquals(OnboardingScreen.CONTACTS, opened.state.screen)
        assertFalse(opened.state.isBusy)
        assertEquals(
            listOf(OnboardingEvent.ShowBriefMessage(ContactsViewModel.MSG_NO_CONNECTION)),
            opened.messages()
        )
    }

    @Test
    fun `leaving the step counts as having seen Track's prompt, either way`() = runTest {
        val skipped = atContacts()
        skipped.vm.onContactsDoneClicked()
        assertEquals(setOf(uid), prompt.dismissed)

        prompt.dismissed.clear()
        val continued = atContacts()
        continued.vm.onContactSubmitted("Ana", "09171234567")
        advanceUntilIdle()
        continued.vm.onContactsDoneClicked()
        assertEquals(setOf(uid), prompt.dismissed)
    }

    @Test
    fun `a guardian never meets the contacts step`() = runTest {
        val joining = open()
        joining.vm.onRoleChosen(UserRole.GUARDIAN)
        advanceUntilIdle()
        joining.vm.onPhoneSkipClicked()
        assertEquals(OnboardingScreen.JOIN, joining.state.screen)
        joining.vm.onSkipJoinClicked()
        assertEquals(OnboardingScreen.DONE, joining.state.screen)

        circles.inviteCodes["ABCD2345"] = "c9" to false
        val joined = open(mode = OnboardingMode.JOIN)
        joined.vm.onJoinCodeChanged("ABCD2345")
        joined.vm.onJoinClicked()
        advanceUntilIdle()
        assertTrue(joined.finished)

        for (opened in listOf(joining, joined)) {
            assertTrue(opened.state.screen != OnboardingScreen.CONTACTS)
            opened.vm.onContactsDoneClicked()
            opened.vm.onTypeContactClicked()
            opened.vm.onPickContactClicked()
            assertTrue(opened.events.none { it is OnboardingEvent.ShowContactEditor || it == OnboardingEvent.LaunchContactPicker })
        }
        assertTrue(prompt.dismissed.isEmpty())
    }

    @Test
    fun `a wearer already set up is never sent to the contacts step, even with no contacts`() = runTest {
        profiles.roles[uid] = UserRole.WEARER
        profiles.bands[uid] = "bandA"
        circles.circlesFlow.value = Result.success(listOf(aCircle()))

        val opened = open()

        assertTrue(opened.finished)
        assertTrue(opened.state.screen != OnboardingScreen.CONTACTS)
        assertTrue(contacts.stored.isEmpty())
        assertEquals(
            OnboardingGate.Step.DONE,
            OnboardingGate.nextStep(ConsentRecord("1.9"), UserRole.WEARER, "bandA")
        )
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
    fun `the joined message names the wearer by first name`() = runTest {
        circles.inviteCodes["ABCD2345"] = "c9" to false
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        // The fake's joined Circle belongs to "Joined Wearer".
        assertTrue(OnboardingEvent.ShowMessage("You joined Joined's Circle.") in opened.events)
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
    fun `a join refused as already a member says so inline and the screen stays`() = runTest {
        // The look-up found nothing (the race: joined on another phone since).
        circles.joinResultOverride = Result.failure(CircleError.AlreadyMember)
        invites.save("ABCD2345", now)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertFalse(opened.finished)
        assertEquals(OnboardingViewModel.MSG_ALREADY_MEMBER, opened.state.alreadyMemberNotice)
        assertNull(opened.state.errorMessage)
        assertNull(invites.code)
    }

    // ── Already in the Circle: Join is never offered (2026-12-07) ────────────

    @Test
    fun `a typed code for a Circle the account guards hides Join and says so`() = runTest {
        circles.inviteCodes["ABCD2345"] = "c9" to false
        circles.circlesFlow.value = Result.success(
            listOf(Circle(id = "c9", ownerName = "Ana Cruz", ownerUid = "uid-ana", memberCount = 2, bandId = "bandB"))
        )
        val opened = open(mode = OnboardingMode.JOIN)

        opened.vm.onJoinCodeChanged("abcd-2345")
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_ALREADY_MEMBER, opened.state.alreadyMemberNotice)
        assertEquals(listOf("ABCD2345"), circles.alreadyJoinedChecks)
        // Join is not offered, and a stray tap joins nothing.
        opened.vm.onJoinClicked()
        advanceUntilIdle()
        assertTrue(circles.joinedCodes.isEmpty())
        assertFalse(opened.finished)
    }

    @Test
    fun `the owner's own code is refused the same way`() = runTest {
        circles.inviteCodes["ABCD2345"] = "c1" to false
        circles.circlesFlow.value = Result.success(listOf(aCircle("c1")))
        val opened = open(mode = OnboardingMode.JOIN)

        opened.vm.onJoinCodeChanged("ABCD2345")
        advanceUntilIdle()
        opened.vm.onJoinClicked()
        advanceUntilIdle()

        assertEquals(OnboardingViewModel.MSG_ALREADY_MEMBER, opened.state.alreadyMemberNotice)
        assertTrue(circles.joinedCodes.isEmpty())
    }

    @Test
    fun `a code for another Circle offers Join, and editing the code clears the line`() = runTest {
        circles.inviteCodes["ABCD2345"] = "c1" to false
        circles.inviteCodes["WXYZ6789"] = "c9" to false
        circles.circlesFlow.value = Result.success(listOf(aCircle("c1")))
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        advanceUntilIdle()
        assertEquals(OnboardingViewModel.MSG_ALREADY_MEMBER, opened.state.alreadyMemberNotice)

        // Half a code: no line, and no look-up.
        opened.vm.onJoinCodeChanged("ABCD")
        advanceUntilIdle()
        assertNull(opened.state.alreadyMemberNotice)

        opened.vm.onJoinCodeChanged("WXYZ6789")
        advanceUntilIdle()
        assertNull(opened.state.alreadyMemberNotice)
        assertEquals(listOf("ABCD2345", "WXYZ6789"), circles.alreadyJoinedChecks)

        opened.vm.onJoinClicked()
        advanceUntilIdle()
        assertEquals(listOf("WXYZ6789"), circles.joinedCodes)
        assertTrue(opened.finished)
    }

    @Test
    fun `a waiting link's code for a Circle already joined is checked on open, and dropped`() = runTest {
        invites.save("ABCD2345", now)
        circles.inviteCodes["ABCD2345"] = "c9" to false
        circles.circlesFlow.value = Result.success(
            listOf(Circle(id = "c9", ownerName = "Ana Cruz", ownerUid = "uid-ana", memberCount = 2, bandId = "bandB"))
        )

        val opened = open(mode = OnboardingMode.JOIN)

        assertEquals(OnboardingViewModel.MSG_ALREADY_MEMBER, opened.state.alreadyMemberNotice)
        assertNull(invites.code)
    }

    @Test
    fun `a failed look-up says nothing and leaves Join to decide`() = runTest {
        circles.inviteCodes["ABCD2345"] = "c9" to false
        circles.alreadyJoinedOverride = Result.failure(CircleError.Network)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onJoinCodeChanged("ABCD2345")
        advanceUntilIdle()

        assertNull(opened.state.alreadyMemberNotice)
        opened.vm.onJoinClicked()
        advanceUntilIdle()
        assertEquals(listOf("ABCD2345"), circles.joinedCodes)
    }

    @Test
    fun `Not now drops the waiting link and leaves`() = runTest {
        invites.save("ABCD2345", now)
        val opened = open(mode = OnboardingMode.JOIN)
        opened.vm.onSkipJoinClicked()

        assertNull(invites.code)
        assertTrue(opened.finished)
    }

    // ── Your phone number (2026-12-10) ───────────────────────────────────────

    private fun TestScope.atPhone(role: UserRole = UserRole.WEARER): Opened {
        val opened = open()
        opened.vm.onRoleChosen(role)
        advanceUntilIdle()
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        return opened
    }

    @Test
    fun `the phone step starts on the stored number, else the account's, else empty`() = runTest {
        phones.phone.value = Result.success("+639171234567")
        phones.suggested = "+639181234567"
        assertEquals("+639171234567", atPhone().state.phoneText)

        phones.phone.value = Result.success(null)
        assertEquals("+639181234567", atPhone().state.phoneText)

        phones.suggested = null
        assertEquals("", atPhone().state.phoneText)
    }

    @Test
    fun `Continue stores the typed number, then goes on`() = runTest {
        val opened = atPhone()
        opened.vm.onPhoneChanged("0917 123 4567")
        opened.vm.onPhoneContinueClicked()
        advanceUntilIdle()

        assertEquals(listOf<String?>("0917 123 4567"), phones.saved)
        assertEquals(Result.success("+639171234567"), phones.phone.value)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
    }

    @Test
    fun `a number that is not a Philippine mobile stays on the step and writes nothing`() = runTest {
        val opened = atPhone(UserRole.GUARDIAN)
        opened.vm.onPhoneChanged("+14155550123")
        opened.vm.onPhoneContinueClicked()
        advanceUntilIdle()

        assertTrue(phones.saved.isEmpty())
        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        assertEquals(OnboardingViewModel.MSG_PHONE_INVALID, opened.state.errorMessage)
    }

    @Test
    fun `Skip for now and an empty Continue write nothing`() = runTest {
        val skipped = atPhone()
        skipped.vm.onPhoneChanged("09171234567")
        skipped.vm.onPhoneSkipClicked()
        assertEquals(OnboardingScreen.PAIR_BAND, skipped.state.screen)

        val empty = atPhone(UserRole.GUARDIAN)
        empty.vm.onPhoneContinueClicked()
        advanceUntilIdle()
        assertEquals(OnboardingScreen.JOIN, empty.state.screen)
        assertTrue(phones.saved.isEmpty())
    }

    @Test
    fun `an unchanged prefill writes nothing, and clearing a stored number removes it`() = runTest {
        phones.phone.value = Result.success("+639171234567")
        val unchanged = atPhone()
        unchanged.vm.onPhoneContinueClicked()
        advanceUntilIdle()
        assertTrue(phones.saved.isEmpty())
        assertEquals(OnboardingScreen.PAIR_BAND, unchanged.state.screen)

        val cleared = atPhone()
        cleared.vm.onPhoneChanged("")
        cleared.vm.onPhoneContinueClicked()
        advanceUntilIdle()
        assertEquals(listOf<String?>(""), phones.saved)
        assertEquals(Result.success(null), phones.phone.value)
    }

    @Test
    fun `a failed save stays on the step with the reason`() = runTest {
        phones.saveResult = Result.failure(com.example.guardband.data.repository.PhoneError.Network)
        val opened = atPhone()
        opened.vm.onPhoneChanged("09171234567")
        opened.vm.onPhoneContinueClicked()
        advanceUntilIdle()

        assertEquals(OnboardingScreen.PHONE, opened.state.screen)
        assertEquals(OnboardingViewModel.MSG_NO_CONNECTION, opened.state.errorMessage)
        assertFalse(opened.state.isBusy)
    }

    @Test
    fun `the pair mode never shows the phone step`() = runTest {
        assertEquals(OnboardingScreen.PAIR_BAND, open(mode = OnboardingMode.PAIR).state.screen)
    }

    // ── The alert-notifications offer (2026-12-11) ──────────────────────────

    /** A guardian, in the gate mode, who has just joined: the offer, or "You're all set". */
    private fun TestScope.joinAsGuardian(mode: OnboardingMode = OnboardingMode.GATE): Opened {
        circles.inviteCodes["ABCD2345"] = "c9" to false
        val opened = open(mode = mode)
        if (mode == OnboardingMode.GATE) {
            opened.vm.onRoleChosen(UserRole.GUARDIAN)
            advanceUntilIdle()
            opened.vm.onPhoneSkipClicked()
        }
        opened.vm.onJoinCodeChanged("ABCD2345")
        opened.vm.onJoinClicked()
        advanceUntilIdle()
        return opened
    }

    @Test
    fun `a join with the watch off offers alert notifications, named after the wearer, before going on`() = runTest {
        alertPrefs.watchEnabled = false
        val opened = joinAsGuardian()

        assertEquals(AlertOffer.Guardian("Joined"), opened.state.alertOffer)
        assertEquals(OnboardingScreen.JOIN, opened.state.screen)
        assertFalse(opened.state.isBusy)
        // The join itself has landed, and says so.
        assertTrue(opened.events.contains(OnboardingEvent.ShowMessage(String.format(OnboardingViewModel.MSG_JOINED, "Joined"))))
    }

    @Test
    fun `a join with the watch on and allowed goes straight on, with no offer`() = runTest {
        val opened = joinAsGuardian()

        assertNull(opened.state.alertOffer)
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
        assertTrue(opened.events.none { it == OnboardingEvent.StartAlertWatch })
    }

    @Test
    fun `the switch on but notifications blocked still offers`() = runTest {
        notificationsAllowed = false
        val opened = joinAsGuardian()

        assertEquals(AlertOffer.Guardian("Joined"), opened.state.alertOffer)
    }

    @Test
    fun `Not now goes on and changes nothing`() = runTest {
        alertPrefs.watchEnabled = false
        val opened = joinAsGuardian()
        opened.vm.onAlertOfferDismissed(AlertOffer.Guardian("Joined"))

        assertNull(opened.state.alertOffer)
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
        assertFalse(alertPrefs.watchEnabled)
        assertTrue(opened.events.none { it == OnboardingEvent.StartAlertWatch })
    }

    @Test
    fun `Turn on with notifications allowed sets the switch, starts the watch and goes on`() = runTest {
        alertPrefs.watchEnabled = false
        val opened = joinAsGuardian()
        opened.vm.onAlertOfferAccepted(canAskPermission = false)

        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.contains(OnboardingEvent.StartAlertWatch))
        assertNull(opened.state.alertOffer)
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
    }

    @Test
    fun `Turn on without the permission asks for it, and a grant starts the watch and goes on`() = runTest {
        alertPrefs.watchEnabled = false
        notificationsAllowed = false
        val opened = joinAsGuardian()
        opened.vm.onAlertOfferAccepted(canAskPermission = true)

        assertTrue(opened.events.contains(OnboardingEvent.RequestNotificationPermission))
        assertNull(opened.state.alertOffer)
        // Waiting on the system prompt.
        assertEquals(OnboardingScreen.JOIN, opened.state.screen)

        notificationsAllowed = true
        opened.vm.onNotificationPermissionResult(granted = true)
        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.contains(OnboardingEvent.StartAlertWatch))
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
    }

    @Test
    fun `a refused permission leaves the switch on and points to the phone's settings`() = runTest {
        alertPrefs.watchEnabled = false
        notificationsAllowed = false
        val opened = joinAsGuardian()
        opened.vm.onAlertOfferAccepted(canAskPermission = true)
        opened.vm.onNotificationPermissionResult(granted = false)

        assertEquals(AlertOffer.Blocked, opened.state.alertOffer)
        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.none { it == OnboardingEvent.StartAlertWatch })

        opened.vm.onAlertOfferAccepted(canAskPermission = false)
        assertTrue(opened.events.contains(OnboardingEvent.OpenNotificationSettings))
        assertNull(opened.state.alertOffer)
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
    }

    @Test
    fun `with no prompt left to show, Turn on goes straight to the blocked dialog, and Not now there goes on`() = runTest {
        alertPrefs.watchEnabled = false
        notificationsAllowed = false
        val opened = joinAsGuardian()
        opened.vm.onAlertOfferAccepted(canAskPermission = false)

        assertEquals(AlertOffer.Blocked, opened.state.alertOffer)
        assertTrue(opened.events.none { it == OnboardingEvent.RequestNotificationPermission })

        // The first dialog's own dismissal, arriving after it was replaced, is ignored.
        opened.vm.onAlertOfferDismissed(AlertOffer.Guardian("Joined"))
        assertEquals(AlertOffer.Blocked, opened.state.alertOffer)

        opened.vm.onAlertOfferDismissed(AlertOffer.Blocked)
        assertNull(opened.state.alertOffer)
        assertEquals(OnboardingScreen.DONE, opened.state.screen)
        assertTrue(opened.events.none { it == OnboardingEvent.OpenNotificationSettings })
    }

    @Test
    fun `a join opened over the tabs offers too, then leaves`() = runTest {
        alertPrefs.watchEnabled = false
        val opened = joinAsGuardian(mode = OnboardingMode.JOIN)

        assertEquals(AlertOffer.Guardian("Joined"), opened.state.alertOffer)
        assertFalse(opened.finished)
        opened.vm.onAlertOfferDismissed(AlertOffer.Guardian("Joined"))
        assertTrue(opened.finished)
    }

    @Test
    fun `a wearer pairing in the gate mode is offered it before the invite`() = runTest {
        alertPrefs.watchEnabled = false
        profiles.roles[uid] = UserRole.WEARER
        val opened = open()
        opened.vm.onBandIdChanged("BandAbc123")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertEquals(AlertOffer.Wearer, opened.state.alertOffer)
        assertEquals(OnboardingScreen.PAIR_BAND, opened.state.screen)
        opened.vm.onAlertOfferAccepted(canAskPermission = false)
        assertTrue(alertPrefs.watchEnabled)
        assertEquals(OnboardingScreen.INVITE, opened.state.screen)
    }

    @Test
    fun `pairing from the Device tab offers nothing`() = runTest {
        alertPrefs.watchEnabled = false
        profiles.roles[uid] = UserRole.GUARDIAN
        val opened = open(mode = OnboardingMode.PAIR)
        opened.vm.onBandIdChanged("BandAbc123")
        opened.vm.onPairClicked()
        advanceUntilIdle()

        assertNull(opened.state.alertOffer)
        assertTrue(opened.finished)
    }

    @Test
    fun `an answer with no offer out does nothing, but a late grant still starts the watch`() = runTest {
        val opened = open()
        opened.vm.onAlertOfferAccepted(canAskPermission = true)
        opened.vm.onAlertOfferDismissed(AlertOffer.Wearer)
        assertTrue(opened.events.none { it == OnboardingEvent.RequestNotificationPermission || it == OnboardingEvent.Finish })

        // A grant arriving for a screen recreated since the request.
        opened.vm.onNotificationPermissionResult(granted = true)
        assertTrue(opened.events.contains(OnboardingEvent.StartAlertWatch))
        assertNull(opened.state.alertOffer)
    }
}
