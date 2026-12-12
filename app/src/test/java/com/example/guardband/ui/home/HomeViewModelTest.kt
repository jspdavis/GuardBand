package com.example.guardband.ui.home

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.ProfileState
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthError
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakeShareTokenRepository
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.contacts.SafetySection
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Home host's gate: no session goes to Login, an unverified password
 * account to the verification gate, an unfinished deletion to finish it, and
 * an account with no consent record to the consent screen - all before the
 * tabs show. A record that cannot be read is a retry, never a way in and
 * never the consent screen.
 *
 * Every way into the app passes through here - a restored session from
 * Splash, an email login, a Google sign-in, the end of sign-up - which is why
 * these are caught here rather than in one sign-in path.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val profiles = FakeUserProfileRepository()
    private val circles = FakeCircleRepository()
    private val invites = FakePendingInviteStore()
    private val bandStore = FakeBandSelectionStore("band-before")
    private val signals = com.example.guardband.ui.notifications.PanicAlarmSignals()
    private val shareTokens = FakeShareTokenRepository()
    private val uid = FakeAuthRepository.DEFAULT_USER.id

    /** The gate under test and every event it has sent so far. */
    private class Opened(val vm: HomeViewModel, val events: List<HomeEvent>) {
        val gate: HomeGateState get() = vm.gate.value
    }

    /**
     * Builds the gate and lets it finish. A verified password account unless
     * a test says otherwise, so the record tests are not stopped at the
     * verification gate first.
     */
    private fun TestScope.open(
        signedIn: Boolean = true,
        verified: Boolean = true,
        providers: Set<SignInProvider> = setOf(SignInProvider.PASSWORD),
        user: User = FakeAuthRepository.DEFAULT_USER,
        settle: Boolean = true,
        setUp: Boolean = true
    ): Opened {
        val auth = FakeAuthRepository(
            signedIn = signedIn,
            emailVerified = verified,
            providers = providers,
            user = user
        )
        // Set up, unless a test says otherwise: these tests are about the
        // gates before onboarding (HomeViewModelOnboardingTest has its own).
        if (setUp) profiles.roles.putIfAbsent(user.id, UserRole.GUARDIAN)
        val vm = HomeViewModel(
            auth, profiles, circles, invites, bandSelectionStore = bandStore, panicSignals = signals,
            shareTokens = shareTokens
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.events.collect { seen += it }
        }
        if (settle) advanceUntilIdle() else runCurrent()
        return Opened(vm, seen)
    }

    /** A profile with a consent record at [version], as sign-up leaves one. */
    private suspend fun agreed(version: String, forUid: String = uid) {
        profiles.finalizeSignUp(
            forUid, "Alex Rivera", "alex@guardband.com", "+639171234567", emptyList(), version
        )
    }

    // ── The share token (feature/web-share) ─────────────────────────────────

    @Test
    fun `an open gate ensures the band's share token once`() = runTest {
        agreed("1.9")

        val opened = open()

        assertEquals(HomeGateState.OPEN, opened.gate)
        assertEquals(1, shareTokens.ensureCalls)
    }

    @Test
    fun `a gate that sends the account to consent does not touch the share token`() = runTest {
        agreed("1.8")

        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertEquals(0, shareTokens.ensureCalls)
    }

    /** Offline, or a ruleset without shareToken: nothing on screen changes. */
    @Test
    fun `a failed share token step leaves the gate open and says nothing`() = runTest {
        agreed("1.9")
        shareTokens.result = Result.failure(BandError.PermissionDenied)

        val opened = open()

        assertEquals(HomeGateState.OPEN, opened.gate)
        assertTrue(opened.events.isEmpty())
    }

    // ── Session ───────────────────────────────────────────────────────────────

    @Test
    fun `no session goes to login without reading the profile`() = runTest {
        val opened = open(signedIn = false)

        assertEquals(listOf<HomeEvent>(HomeEvent.NavigateToLogin), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
        assertEquals(0, profiles.profileStateCalls)
        assertEquals(0, profiles.consentRecordCalls)
    }

    // ── Consent present ───────────────────────────────────────────────────────

    /** Agreed before the Safety tab (notice 1.6): asked again, once (ConsentGate.MINIMUM_VERSION). */
    @Test
    fun `consent at 1_0 goes to the consent screen again`() = runTest {
        agreed("1.0")

        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
    }

    @Test
    fun `consent at 1_9 lets the user straight in`() = runTest {
        agreed("1.9")

        val opened = open()

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    /** The gate only reads: the consent screen's Agree is the one write. */
    @Test
    fun `an account with consent is never rewritten by the gate`() = runTest {
        agreed("1.0")
        val finalizeCallsBefore = profiles.finalizeSignUpCalls

        open()

        assertEquals(0, profiles.recordConsentCalls)
        assertEquals(0, profiles.saveProfileCalls)
        assertEquals(finalizeCallsBefore, profiles.finalizeSignUpCalls)
        assertEquals("1.0", profiles.recordedConsent[uid])
    }

    /**
     * Sign-up's own write stored the consent, so the user who has just
     * finished the wizard walks through: no flag, no second consent step.
     */
    @Test
    fun `a user who just finished sign-up is not asked again`() = runTest {
        profiles.finalizeSignUp(
            uid, "Alex Rivera", "alex@guardband.com", "+639171234567", emptyList(),
            UserProfileRepository.CONSENT_VERSION
        )

        val opened = open()

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    @Test
    fun `a pinned consent record at the minimum version is honoured`() = runTest {
        profiles.consentRecordResult = Result.success(ConsentRecord(version = "1.9"))

        assertEquals(HomeGateState.OPEN, open().gate)
    }

    /** Notice 1.9 put a live incident page on the web: an older agreement is asked again, once. */
    @Test
    fun `a consent record older than 1_9 goes to the consent screen`() = runTest {
        profiles.consentRecordResult = Result.success(ConsentRecord(version = "1.8"))

        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
    }

    // ── Consent absent ────────────────────────────────────────────────────────

    /** The Console-made account and the missing Google record, after provisioning. */
    @Test
    fun `a profile with no consent record goes to the consent screen`() = runTest {
        profiles.saveProfile(uid, "Alex Rivera", "alex@guardband.com")

        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    /** No record at all (provisioning's write failed): no consent either. */
    @Test
    fun `an account with no record yet goes to the consent screen`() = runTest {
        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    @Test
    fun `the gate itself writes nothing`() = runTest {
        profiles.saveProfile(uid, "Alex Rivera", "alex@guardband.com")
        val savesBefore = profiles.saveProfileCalls

        open()

        assertEquals(0, profiles.recordConsentCalls)
        assertEquals(savesBefore, profiles.saveProfileCalls)
        assertEquals(0, profiles.finalizeSignUpCalls)
    }

    /** One account's consent says nothing about the account now signed in. */
    @Test
    fun `switching to a different account checks that account's own record`() = runTest {
        agreed(UserProfileRepository.CONSENT_VERSION)
        val other = User(id = "uid-2", name = "Sam Cruz", email = "sam@guardband.com")

        val opened = open(user = other)

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    @Test
    fun `switching to a different account that has agreed lets it in`() = runTest {
        profiles.saveProfile(uid, "Alex Rivera", "alex@guardband.com")
        agreed("1.9", forUid = "uid-2")
        val other = User(id = "uid-2", name = "Sam Cruz", email = "sam@guardband.com")

        assertEquals(HomeGateState.OPEN, open(user = other).gate)
    }

    // ── Read failed ───────────────────────────────────────────────────────────

    /** Offline or refused: a retry, not the app and not the consent screen. */
    @Test
    fun `a failed consent read offers retry, never the consent screen`() = runTest {
        profiles.consentRecordResult = Result.failure(AuthError.Network)

        val opened = open()

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.FAILED, opened.gate)
    }

    /**
     * Until 2026-10-14 a failed marker read let the user in. Now it cannot:
     * "could not tell" would open the app to an account with no consent.
     */
    @Test
    fun `a failed marker read offers retry rather than letting the user in`() = runTest {
        profiles.profileStateResult = Result.failure(AuthError.Network)

        val opened = open()

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.FAILED, opened.gate)
        assertEquals(0, profiles.consentRecordCalls)
    }

    @Test
    fun `a refused read offers retry`() = runTest {
        profiles.consentRecordResult = Result.failure(AuthError.PermissionDenied)

        assertEquals(HomeGateState.FAILED, open().gate)
    }

    /** An RTDB read made offline does not fail; it waits. The timeout ends it. */
    @Test
    fun `a read that never answers becomes a retry after the timeout`() = runTest {
        profiles.readsHeldUntil = CompletableDeferred()

        val opened = open(settle = false)
        advanceTimeBy(HomeViewModel.GATE_READ_TIMEOUT_MS - 1)
        runCurrent()
        assertEquals(HomeGateState.CHECKING, opened.gate)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(HomeGateState.FAILED, opened.gate)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `retry after a failure lets a consenting user in`() = runTest {
        agreed("1.9")
        profiles.consentRecordResult = Result.failure(AuthError.Network)
        val opened = open()
        assertEquals(HomeGateState.FAILED, opened.gate)

        profiles.consentRecordResult = null
        opened.vm.onRetryClicked()
        advanceUntilIdle()

        assertEquals(HomeGateState.OPEN, opened.gate)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `retry after a failure can still find no consent`() = runTest {
        profiles.consentRecordResult = Result.failure(AuthError.Network)
        val opened = open()

        profiles.consentRecordResult = null
        opened.vm.onRetryClicked()
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
    }

    @Test
    fun `retry is ignored unless the read failed`() = runTest {
        agreed("1.9")
        val opened = open()
        val readsBefore = profiles.consentRecordCalls

        opened.vm.onRetryClicked()
        advanceUntilIdle()

        assertEquals(readsBefore, profiles.consentRecordCalls)
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    // ── Still loading ─────────────────────────────────────────────────────────

    /** No flash of the tabs, and none of the consent screen, mid-read. */
    @Test
    fun `while the record is loading the tabs stay covered and nothing navigates`() = runTest {
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held

        val opened = open(settle = false)

        assertEquals(HomeGateState.CHECKING, opened.gate)
        assertTrue(opened.events.isEmpty())

        held.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
    }

    // ── Pending deletion ──────────────────────────────────────────────────────

    /** Profile removed, Auth delete failed, user gave up: back to finish it. */
    @Test
    fun `an unfinished deletion is resumed instead of opening the tabs`() = runTest {
        profiles.pendingDeletion += uid

        val opened = open()

        assertEquals(listOf<HomeEvent>(HomeEvent.ResumeDeletion), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    /** The marker has no consent under it; deletion still wins. */
    @Test
    fun `a pending deletion wins over missing consent`() = runTest {
        profiles.pendingDeletion += uid

        assertEquals(listOf<HomeEvent>(HomeEvent.ResumeDeletion), open().events)
        assertEquals(0, profiles.consentRecordCalls)
    }

    @Test
    fun `another account's marker does not redirect this one`() = runTest {
        agreed("1.9")
        profiles.pendingDeletion += "uid-somebody-else"

        val opened = open()

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    @Test
    fun `a pinned pending state is honoured`() = runTest {
        profiles.profileStateResult = Result.success(ProfileState.DELETION_PENDING)

        assertEquals(listOf<HomeEvent>(HomeEvent.ResumeDeletion), open().events)
    }

    // ── The verification gate ─────────────────────────────────────────────────

    @Test
    fun `an unverified password account is sent to verify, not into the tabs`() = runTest {
        val opened = open(verified = false)

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireEmailVerification), opened.events)
        assertEquals(HomeGateState.CHECKING, opened.gate)
    }

    /** Google proved the address; there is no inbox step to wait for. */
    @Test
    fun `a google account is never gated on verification`() = runTest {
        agreed("1.9")

        val opened = open(verified = false, providers = setOf(SignInProvider.GOOGLE))

        assertTrue(opened.events.isEmpty())
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    /** No flow could verify it, so locking it out would strand it. */
    @Test
    fun `an account with no known provider is not gated on verification`() = runTest {
        agreed("1.9")

        assertTrue(open(verified = false, providers = emptySet()).events.isEmpty())
    }

    /**
     * The gate is synchronous and comes first. The record reads are skipped;
     * the gate screen's "Delete this account" reaches Account information,
     * which resumes a pending deletion itself.
     */
    @Test
    fun `the verification gate comes before the record checks`() = runTest {
        profiles.pendingDeletion += uid

        assertEquals(
            listOf<HomeEvent>(HomeEvent.RequireEmailVerification),
            open(verified = false).events
        )
        assertEquals(0, profiles.profileStateCalls)
        assertEquals(0, profiles.consentRecordCalls)
    }

    @Test
    fun `a verified account with a pending deletion still resumes it`() = runTest {
        profiles.pendingDeletion += uid

        assertEquals(listOf<HomeEvent>(HomeEvent.ResumeDeletion), open(verified = true).events)
    }

    // ── Host navigation ───────────────────────────────────────────────────────

    @Test
    fun `see all on the recent alerts panel asks the host for the alert history`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onSeeAllAlertsClicked()
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
        // Navigation, not a gate change: the gate stays where it was.
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    @Test
    fun `the Device tab's contacts row asks the host for the Contacts tab`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onContactsSummaryClicked()
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowContacts), opened.events)
        assertEquals(SafetySection.CONTACTS, opened.vm.safetySection.value)
        assertEquals(HomeGateState.OPEN, opened.gate)
    }

    @Test
    fun `a Safety section asked for is held until the tab shows it`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onSafetySectionRequested(SafetySection.WATCHING)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowContacts), opened.events)
        assertEquals(SafetySection.WATCHING, opened.vm.safetySection.value)

        opened.vm.onSafetySectionShown()
        assertEquals(null, opened.vm.safetySection.value)
    }

    @Test
    fun `Track's switcher being open has the host dim the bar, until it closes`() = runTest {
        agreed("1.9")
        val opened = open()
        assertEquals(false, opened.vm.trackSwitcherOpen.value)

        opened.vm.onTrackSwitcherOpened()
        assertEquals(true, opened.vm.trackSwitcherOpen.value)

        // A tap on the host's dim, or Track closing it: either way, closed.
        opened.vm.onTrackSwitcherClosed()
        assertEquals(false, opened.vm.trackSwitcherOpen.value)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `View Map on a Watching card chooses that Circle and its band, then shows Track`() = runTest {
        agreed("1.9")
        val circleStore = com.example.guardband.testing.FakeCircleSelectionStore("personal")
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true, providers = setOf(SignInProvider.PASSWORD)),
            profiles.also { it.roles.putIfAbsent(uid, UserRole.GUARDIAN) }, circles, invites,
            bandSelectionStore = bandStore, circleSelectionStore = circleStore, panicSignals = signals
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        advanceUntilIdle()
        seen.clear()

        vm.onViewCircleOnTrack("circle-x", "band-x")
        advanceUntilIdle()

        assertEquals("circle-x", circleStore.selected.value)
        assertEquals("band-x", bandStore.selected.value)
        assertEquals(listOf<HomeEvent>(HomeEvent.ShowTrack), seen)
    }

    // ── A tapped notification ─────────────────────────────────────────────────

    @Test
    fun `an alert notification opens alert history once the gate is open`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
    }

    @Test
    fun `the watch notification opens alert notifications`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_NOTIFICATIONS)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertNotifications), opened.events)
    }

    /** Tapped on a cold start: held while the record is read, then opened. */
    @Test
    fun `a target requested while the gate checks waits for it to open`() = runTest {
        agreed("1.9")
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        runCurrent()
        assertTrue(opened.events.isEmpty())

        held.complete(Unit)
        advanceUntilIdle()
        assertEquals(HomeGateState.OPEN, opened.gate)
        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
    }

    @Test
    fun `a held target is dropped when there is no session`() = runTest {
        val opened = open(signedIn = false, settle = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.NavigateToLogin), opened.events)
    }

    @Test
    fun `a held target is dropped for the consent screen`() = runTest {
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)

        held.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
    }

    @Test
    fun `a held target is dropped for a pending deletion`() = runTest {
        profiles.pendingDeletion += uid
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)

        held.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ResumeDeletion), opened.events)
    }

    @Test
    fun `a target is never a way past the verification gate`() = runTest {
        val opened = open(verified = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireEmailVerification), opened.events)
    }

    /** "Could not tell" is not "no": the target survives for the Retry. */
    @Test
    fun `a held target survives a failed read and opens after retry`() = runTest {
        agreed("1.9")
        profiles.consentRecordResult = Result.failure(AuthError.Network)
        val opened = open()
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        assertEquals(HomeGateState.FAILED, opened.gate)
        assertTrue(opened.events.isEmpty())

        profiles.consentRecordResult = null
        opened.vm.onRetryClicked()
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
    }

    // ── The band that alerted (2026-12-06) ────────────────────────────────────

    @Test
    fun `an alert's band is chosen before alert history opens`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY, "band-ana")
        advanceUntilIdle()

        assertEquals("band-ana", bandStore.selected.value)
        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
    }

    @Test
    fun `a held band is chosen only once the gate opens`() = runTest {
        agreed("1.9")
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY, "band-ana")
        runCurrent()
        assertEquals("band-before", bandStore.selected.value)

        held.complete(Unit)
        advanceUntilIdle()
        assertEquals("band-ana", bandStore.selected.value)
    }

    @Test
    fun `a held band is dropped with its target`() = runTest {
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY, "band-ana")

        held.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertEquals("band-before", bandStore.selected.value)
    }

    @Test
    fun `no band, or the watch notification, leaves the choice alone`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_HISTORY)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.ALERT_NOTIFICATIONS, "band-ana")
        advanceUntilIdle()

        assertEquals("band-before", bandStore.selected.value)
    }

    // ── A panic notification's tap (Batch C1; Track since 2026-12-12) ─────────

    @Test
    fun `a panic's tap chooses the band, counts as opening the panic and shows Track`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana", 12L)
        advanceUntilIdle()

        assertEquals("band-ana", bandStore.selected.value)
        assertEquals(setOf(com.example.guardband.ui.notifications.PanicKey("band-ana", 12L)), signals.opened.value)
        assertEquals(listOf<HomeEvent>(HomeEvent.ShowPanicOnTrack("band-ana", 12L)), opened.events)
    }

    @Test
    fun `a panic's tap waits for the gate, and is dropped with it`() = runTest {
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val opened = open(settle = false)
        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana", 12L)

        held.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.RequireConsent), opened.events)
        assertTrue(signals.opened.value.isEmpty())
    }

    @Test
    fun `a panic's tap without its panic opens alert history`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana")
        advanceUntilIdle()

        assertEquals(listOf<HomeEvent>(HomeEvent.ShowAlertHistory), opened.events)
        assertTrue(signals.opened.value.isEmpty())
    }

    @Test
    fun `opening a panic's incident from the app counts as opening it, and a check-in opens nothing`() = runTest {
        agreed("1.9")
        val opened = open()

        opened.vm.onOpenIncident(com.example.guardband.testing.FakeAlertRepository.alert(5, "PANIC", deviceId = "band-ana"))
        opened.vm.onOpenIncident(com.example.guardband.testing.FakeAlertRepository.alert(6, "CHECKIN", deviceId = "band-ana"))
        advanceUntilIdle()

        assertEquals(setOf(com.example.guardband.ui.notifications.PanicKey("band-ana", 5L)), signals.opened.value)
        assertEquals(listOf<HomeEvent>(HomeEvent.ShowIncident(5L)), opened.events)
    }
}
