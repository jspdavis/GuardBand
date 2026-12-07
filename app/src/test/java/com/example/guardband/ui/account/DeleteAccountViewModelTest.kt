package com.example.guardband.ui.account

import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.repository.AuthError
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.CircleError
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.auth.GoogleIdTokenResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Delete account state machine: which credential it asks for, the order of
 * the two deletes, and what a retry resumes.
 *
 * The repositories themselves are not covered — `reauthenticate` and `delete`
 * need a real `FirebaseAuth`, and the project declares no mocking library. The
 * logic worth protecting is the sequencing and the guards, and all of that
 * lives here.
 *
 * Unlike the older ViewModel tests, these collect the event channel into
 * [events] and drive the dispatcher with `advanceUntilIdle` rather than
 * relying on `events.first()` to suspend at the right moment. This flow emits
 * several events in a row, so "the first one" is not a useful question, and a
 * retry has to be stepped through deliberately.
 *
 * No Robolectric: nothing here reaches `android.util.Patterns`.
 * [com.example.guardband.utils.InputValidator.isBlank] is plain Kotlin.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeleteAccountViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val auth = FakeAuthRepository(signedIn = true)
    private val profiles = FakeUserProfileRepository()
    private val circles = FakeCircleRepository(FakeAuthRepository.DEFAULT_USER.id)
    private val bands = FakeBandRepository()
    // Lazy, so it is built after MainDispatcherRule has swapped in Main: the
    // ViewModel reads the deletion marker from init.
    private val viewModel by lazy { DeleteAccountViewModel(auth, profiles, circles, bands) }

    private val uid = FakeAuthRepository.DEFAULT_USER.id

    /** Every event the ViewModel has emitted, in order. */
    private val events = mutableListOf<DeleteAccountEvent>()

    private val state get() = viewModel.uiState.value

    /**
     * Starts the event collector. Every test calls this first.
     *
     * On [UnconfinedTestDispatcher] deliberately, which is the documented way
     * to drain a flow into a list: the collector resumes the moment an element
     * is available, so the list is current without a test having to work out
     * how many dispatches each emission is behind.
     */
    private fun TestScope.collectEvents() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.events.collect { events += it }
        }
    }

    /** The row, then Delete in the modal. Nothing is written by either. */
    private fun TestScope.confirmDelete() {
        viewModel.onDeleteAccountClicked()
        viewModel.onConfirmed()
        advanceUntilIdle()
    }

    /** The ordinary path for a password account, run to completion. */
    private fun TestScope.submitPassword(password: String = "password123") {
        confirmDelete()
        viewModel.onPasswordSubmitted(password)
        advanceUntilIdle()
    }

    // ── Choosing the credential ───────────────────────────────────────────────

    @Test
    fun `a password account is asked for its password`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.PASSWORD)

        confirmDelete()

        assertEquals(SignInProvider.PASSWORD, state.method)
        assertEquals(
            listOf(DeleteAccountEvent.ShowConfirmation, DeleteAccountEvent.AskForPassword),
            events
        )
    }

    @Test
    fun `a google account is asked for a fresh token`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)

        confirmDelete()

        assertEquals(SignInProvider.GOOGLE, state.method)
        assertEquals(
            listOf(DeleteAccountEvent.ShowConfirmation, DeleteAccountEvent.RequestGoogleIdToken),
            events
        )
    }

    /**
     * A linked account could report both. Password wins: either credential
     * satisfies Firebase, so the tie-break is UX, and typing a password needs
     * no chooser and no second account picked by mistake.
     */
    @Test
    fun `a mixed account is asked for its password, not google`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE, SignInProvider.PASSWORD)

        confirmDelete()

        assertEquals(SignInProvider.PASSWORD, state.method)
        assertTrue(DeleteAccountEvent.AskForPassword in events)
        assertFalse(DeleteAccountEvent.RequestGoogleIdToken in events)
    }

    /** No recognised provider: it refuses to start rather than guessing one. */
    @Test
    fun `an account with no usable provider cannot start the flow`() = runTest {
        collectEvents()
        auth.providers = emptySet()

        viewModel.onDeleteAccountClicked()
        advanceUntilIdle()

        assertEquals(
            listOf(
                DeleteAccountEvent.ShowMessage(DeleteAccountViewModel.MSG_CANNOT_REAUTHENTICATE)
            ),
            events
        )
        assertEquals(DeleteAccountStep.IDLE, state.step)
        assertNull(state.method)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
    }

    @Test
    fun `no session sends the user to login and deletes nothing`() = runTest {
        val signedOut = FakeAuthRepository(signedIn = false)
        val vm = DeleteAccountViewModel(signedOut, profiles, circles, bands)
        val seen = mutableListOf<DeleteAccountEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.events.collect { seen += it }
        }

        vm.onDeleteAccountClicked()
        advanceUntilIdle()

        assertEquals(
            listOf(
                DeleteAccountEvent.ShowMessage(DeleteAccountViewModel.MSG_SESSION_EXPIRED),
                DeleteAccountEvent.NavigateToLogin
            ),
            seen
        )
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, signedOut.deleteAccountCalls)
    }

    // ── Cancelling ────────────────────────────────────────────────────────────

    @Test
    fun `cancel before anything is written resets the flow`() = runTest {
        collectEvents()

        viewModel.onDeleteAccountClicked()
        viewModel.onCancelled()
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.IDLE, state.step)
        assertNull(state.method)
        assertEquals(0, profiles.markDeletionPendingCalls)
    }

    @Test
    fun `the modal alone writes nothing`() = runTest {
        collectEvents()

        confirmDelete()

        assertEquals(0, auth.reauthenticateWithPasswordCalls)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
    }

    // ── Re-authentication ─────────────────────────────────────────────────────

    @Test
    fun `a blank password is refused without calling the repository`() = runTest {
        collectEvents()

        confirmDelete()
        viewModel.onPasswordSubmitted("   ")
        advanceUntilIdle()

        assertTrue(
            DeleteAccountEvent.ShowMessage(DeleteAccountViewModel.MSG_PASSWORD_REQUIRED) in events
        )
        assertEquals(0, auth.reauthenticateWithPasswordCalls)
    }

    @Test
    fun `the password is forwarded untouched`() = runTest {
        collectEvents()

        submitPassword("  spaces inside  ")

        assertEquals("  spaces inside  ", auth.lastReauthPassword)
    }

    @Test
    fun `a wrong password fails the flow and deletes nothing`() = runTest {
        collectEvents()
        auth.reauthenticateWithPasswordResult = Result.failure(AuthError.InvalidCredentials)

        submitPassword()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_WRONG_PASSWORD, state.errorMessage)
        assertFalse(state.reauthenticated)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
    }

    @Test
    fun `an unmapped reauth failure gets the generic wording`() = runTest {
        collectEvents()
        auth.reauthenticateWithPasswordResult = Result.failure(AuthError.Unknown(null))

        submitPassword()

        assertEquals(DeleteAccountViewModel.MSG_REAUTH_FAILED, state.errorMessage)
        assertEquals(0, profiles.markDeletionPendingCalls)
    }

    @Test
    fun `a dead session found during reauth sends the user to login`() = runTest {
        collectEvents()
        auth.reauthenticateWithPasswordResult = Result.failure(AuthError.NotSignedIn)

        submitPassword()

        assertEquals(DeleteAccountStep.IDLE, state.step)
        assertTrue(DeleteAccountEvent.NavigateToLogin in events)
        assertEquals(0, profiles.markDeletionPendingCalls)
    }

    @Test
    fun `the wrong google account is named as such`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)
        auth.reauthenticateWithGoogleResult = Result.failure(AuthError.UserMismatch)

        confirmDelete()
        viewModel.onGoogleIdToken("token-1")
        advanceUntilIdle()

        assertEquals("token-1", auth.lastReauthGoogleIdToken)
        assertEquals(DeleteAccountViewModel.MSG_WRONG_GOOGLE_ACCOUNT, state.errorMessage)
        assertEquals(0, profiles.markDeletionPendingCalls)
    }

    /** Dismissing the chooser is a deliberate back-out, so it says nothing. */
    @Test
    fun `a cancelled chooser is silent and resets the flow`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)

        confirmDelete()
        viewModel.onGoogleError(GoogleIdTokenResult.Cancelled)
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.IDLE, state.step)
        assertNull(state.errorMessage)
        assertEquals(0, auth.reauthenticateWithGoogleCalls)
        assertFalse(events.any { it is DeleteAccountEvent.ShowMessage })
    }

    @Test
    fun `an unavailable chooser is reported`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)

        confirmDelete()
        viewModel.onGoogleError(GoogleIdTokenResult.Unavailable)
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_GOOGLE_UNAVAILABLE, state.errorMessage)
    }

    @Test
    fun `a configuration failure is reported without claiming no account exists`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)

        confirmDelete()
        viewModel.onGoogleError(GoogleIdTokenResult.NotConfigured)
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_GOOGLE_NOT_CONFIGURED, state.errorMessage)
    }

    @Test
    fun `a blocked provider is reported on its own`() = runTest {
        collectEvents()
        auth.providers = setOf(SignInProvider.GOOGLE)

        confirmDelete()
        viewModel.onGoogleError(GoogleIdTokenResult.TemporarilyBlocked)
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_GOOGLE_BLOCKED, state.errorMessage)
    }

    /**
     * A Google-only account has no password to fall back to, so this screen
     * must not suggest one.
     */
    @Test
    fun `the configuration message does not offer a password instead`() {
        assertFalse(
            DeleteAccountViewModel.MSG_GOOGLE_NOT_CONFIGURED.lowercase().contains("password")
        )
    }

    // ── The deletes, in order ─────────────────────────────────────────────────

    @Test
    fun `success removes the data, then the account, then leaves`() = runTest {
        collectEvents()
        profiles.saveProfile(uid, "Alex Rivera", "alex@guardband.com")

        submitPassword()

        assertEquals(listOf(uid), profiles.markedUids)
        assertEquals(1, auth.deleteAccountCalls)
        assertFalse(profiles.saved.containsKey(uid))
        // The marker stays: no session is left that could clear it.
        assertTrue(uid in profiles.pendingDeletion)
        assertEquals(DeleteAccountStep.DONE, state.step)
        assertTrue(state.profileDeleted)
        assertNull(state.errorMessage)
        assertEquals(DeleteAccountEvent.NavigateToLogin, events.last())
    }

    /** `delete()` ends the session itself; the explicit signOut is belt and braces. */
    @Test
    fun `the session is signed out once the account is gone`() = runTest {
        collectEvents()

        submitPassword()

        assertEquals(1, auth.signOutCalls)
        assertFalse(auth.isLoggedIn())
    }

    /**
     * The data goes first, while `auth.uid` can still authorise it. If that
     * write fails the account must be left alone, which is also what proves the
     * order.
     */
    @Test
    fun `a failed data delete leaves the account alone`() = runTest {
        collectEvents()
        profiles.markDeletionPendingResult = Result.failure(AuthError.Unknown(null))

        submitPassword()

        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_DATA_DELETE_FAILED, state.errorMessage)
        assertFalse(state.profileDeleted)
        assertTrue(state.reauthenticated)
    }

    @Test
    fun `a refused data delete says so`() = runTest {
        collectEvents()
        profiles.markDeletionPendingResult = Result.failure(AuthError.PermissionDenied)

        submitPassword()

        assertEquals(DeleteAccountViewModel.MSG_DATA_DELETE_REFUSED, state.errorMessage)
    }

    @Test
    fun `a failed account delete reports the data as already gone`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))

        submitPassword()

        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_ACCOUNT_DELETE_FAILED, state.errorMessage)
        assertTrue(state.profileDeleted)
        assertTrue(state.isUnfinished)
    }

    // ── Circles and the band's shared records (2026-12-06) ────────────────────

    @Test
    fun `success leaves the circles and clears the band's records before the marker`() = runTest {
        collectEvents()

        submitPassword()

        assertEquals(1, circles.removeAccountCalls)
        assertEquals(1, bands.removeRecordsCalls)
        assertEquals(1, profiles.markDeletionPendingCalls)
        assertTrue(state.sharesRemoved)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    /** A failure here also proves the order: nothing after it has run. */
    @Test
    fun `a failed circle removal deletes nothing else`() = runTest {
        collectEvents()
        circles.removeAccountResult = Result.failure(CircleError.Network)

        submitPassword()

        assertEquals(0, bands.removeRecordsCalls)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_CIRCLES_DELETE_FAILED, state.errorMessage)
        assertFalse(state.sharesRemoved)
        assertFalse(state.profileDeleted)
    }

    @Test
    fun `a failed band clean-up stops before the marker`() = runTest {
        collectEvents()
        bands.removeRecordsResult = Result.failure(BandError.Network)

        submitPassword()

        assertEquals(1, circles.removeAccountCalls)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
        assertEquals(DeleteAccountViewModel.MSG_CIRCLES_DELETE_FAILED, state.errorMessage)
    }

    // ── The band's reports (2026-12-06) ───────────────────────────────────────

    @Test
    fun `the band's reports are wiped after the marker and before the sign-in`() = runTest {
        collectEvents()
        profiles.bands[uid] = "band-me"
        val order = mutableListOf<String>()
        bands.onRemoveRecords = { order += "records" }
        bands.onWipeReports = {
            order += if (uid in profiles.pendingDeletion) "wipe after marker" else "wipe before marker"
        }

        submitPassword()

        assertEquals(listOf("records", "wipe after marker"), order)
        assertEquals("band-me", profiles.keptBands[uid])
        assertEquals(1, bands.wipeReportsCalls)
        assertTrue(state.reportsWiped)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `a guardian's marker keeps no band and the wipe finds nothing`() = runTest {
        collectEvents()

        submitPassword()

        assertTrue(profiles.keptBands.containsKey(uid))
        assertEquals(null, profiles.keptBands[uid])
        assertEquals(1, bands.wipeReportsCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `a failed band read writes no marker`() = runTest {
        collectEvents()
        profiles.ownBandResult = Result.failure(AuthError.Network)

        submitPassword()

        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, bands.wipeReportsCalls)
        assertEquals(0, auth.deleteAccountCalls)
        assertFalse(state.profileDeleted)
        assertEquals(DeleteAccountViewModel.MSG_NO_CONNECTION, state.errorMessage)
    }

    @Test
    fun `a failed wipe keeps the sign-in and says what is left`() = runTest {
        collectEvents()
        bands.wipeReportsResult = Result.failure(BandError.Network)

        submitPassword()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_REPORTS_DELETE_FAILED, state.errorMessage)
        assertTrue(state.profileDeleted)
        assertFalse(state.reportsWiped)
        assertTrue(state.isUnfinished)
        assertEquals(0, auth.deleteAccountCalls)
    }

    @Test
    fun `retry after a failed wipe wipes again without a second marker`() = runTest {
        collectEvents()
        bands.wipeReportsResult = Result.failure(BandError.Network)
        submitPassword()

        bands.wipeReportsResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(2, bands.wipeReportsCalls)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `retry after a failed account delete does not wipe again`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()

        auth.deleteAccountResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(1, bands.wipeReportsCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `resuming a pending deletion wipes the band before the sign-in`() = runTest {
        profiles.pendingDeletion += uid
        val (vm, _) = revisit()
        val order = mutableListOf<String>()
        bands.onWipeReports = { order += "wipe" }

        vm.onRetryClicked()
        advanceUntilIdle()
        vm.onPasswordSubmitted("password123")
        advanceUntilIdle()

        assertEquals(listOf("wipe"), order)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, vm.uiState.value.step)
    }

    @Test
    fun `retry after a failed circle removal runs every step`() = runTest {
        collectEvents()
        circles.removeAccountResult = Result.failure(CircleError.Network)
        submitPassword()

        circles.removeAccountResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(2, circles.removeAccountCalls)
        assertEquals(1, bands.removeRecordsCalls)
        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `retry after a failed account delete does not remove the circles again`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()

        auth.deleteAccountResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(1, circles.removeAccountCalls)
        assertEquals(1, bands.removeRecordsCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    // ── Retry ─────────────────────────────────────────────────────────────────

    /** The whole point of the guards: the data delete is not run twice. */
    @Test
    fun `retry after a failed account delete re-runs only the account delete`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()

        auth.deleteAccountResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(2, auth.deleteAccountCalls)
        assertEquals(1, auth.reauthenticateWithPasswordCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    @Test
    fun `retry after a failed data delete re-runs both steps`() = runTest {
        collectEvents()
        profiles.markDeletionPendingResult = Result.failure(AuthError.Unknown(null))
        submitPassword()

        profiles.markDeletionPendingResult = Result.success(Unit)
        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(2, profiles.markDeletionPendingCalls)
        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(1, auth.reauthenticateWithPasswordCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    /** No fresh credential yet, so Retry has to ask for one rather than call again. */
    @Test
    fun `retry after a wrong password asks for the password again`() = runTest {
        collectEvents()
        auth.reauthenticateWithPasswordResult = Result.failure(AuthError.InvalidCredentials)
        submitPassword()
        events.clear()

        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(listOf(DeleteAccountEvent.AskForPassword), events)
        assertEquals(1, auth.reauthenticateWithPasswordCalls)
    }

    /**
     * Firebase closed the window between the re-auth and the delete, so the
     * guard has to be given up and the credential asked for a second time.
     */
    @Test
    fun `a recent-login failure sends retry back through the prompt`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.RequiresRecentLogin)
        submitPassword()

        assertTrue(state.profileDeleted)
        assertFalse(state.reauthenticated)
        assertEquals(DeleteAccountViewModel.MSG_NEEDS_RECENT_LOGIN, state.errorMessage)

        events.clear()
        viewModel.onRetryClicked()
        advanceUntilIdle()
        assertEquals(listOf(DeleteAccountEvent.AskForPassword), events)

        auth.deleteAccountResult = Result.success(Unit)
        viewModel.onPasswordSubmitted("password123")
        advanceUntilIdle()

        // Still one data delete: the second credential does not undo the guard.
        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(2, auth.deleteAccountCalls)
        assertEquals(2, auth.reauthenticateWithPasswordCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    // ── The point of no return ────────────────────────────────────────────────

    /**
     * Once the data is gone the user must keep a way to finish, so Cancel
     * cannot drop them back to an idle screen that says nothing is wrong.
     */
    @Test
    fun `cancel is ignored once the data is already deleted`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()

        viewModel.onCancelled()
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertTrue(state.profileDeleted)
        assertEquals(DeleteAccountViewModel.MSG_ACCOUNT_DELETE_FAILED, state.errorMessage)
    }

    /** Tapping the row again in that state resumes rather than re-confirming. */
    @Test
    fun `the row resumes an unfinished delete instead of re-confirming`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()
        events.clear()

        auth.deleteAccountResult = Result.success(Unit)
        viewModel.onDeleteAccountClicked()
        advanceUntilIdle()

        assertFalse(DeleteAccountEvent.ShowConfirmation in events)
        assertEquals(1, profiles.markDeletionPendingCalls)
        assertEquals(2, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, state.step)
    }

    /**
     * Signed out between the two deletes: the data is gone and the account is
     * not, and no retry on this device can fix it, so the message says what to
     * do next instead of pretending Retry will work.
     */
    @Test
    fun `a session lost after the data delete explains what is left`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))
        submitPassword()
        auth.forceSignOut()

        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, state.step)
        assertEquals(DeleteAccountViewModel.MSG_SESSION_LOST_MID_DELETE, state.errorMessage)
        assertTrue(state.profileDeleted)
    }

    @Test
    fun `a finished flow is inert`() = runTest {
        collectEvents()

        submitPassword()
        assertEquals(DeleteAccountStep.DONE, state.step)

        viewModel.onDeleteAccountClicked()
        advanceUntilIdle()

        assertEquals(1, auth.deleteAccountCalls)
        assertEquals(1, profiles.markDeletionPendingCalls)
    }

    // ── The deletion marker: resuming on a later visit ────────────────────────

    /** A fresh ViewModel, as a later visit or a new sign-in would build. */
    private fun TestScope.revisit(
        providers: Set<SignInProvider> = setOf(SignInProvider.PASSWORD)
    ): Pair<DeleteAccountViewModel, MutableList<DeleteAccountEvent>> {
        auth.providers = providers
        val vm = DeleteAccountViewModel(auth, profiles, circles, bands)
        val seen = mutableListOf<DeleteAccountEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.events.collect { seen += it }
        }
        advanceUntilIdle()
        return vm to seen
    }

    @Test
    fun `the data is replaced by the marker before the account is deleted`() = runTest {
        collectEvents()
        auth.deleteAccountResult = Result.failure(AuthError.Unknown(null))

        submitPassword()

        assertTrue(uid in profiles.pendingDeletion)
        assertEquals(1, auth.deleteAccountCalls)
        assertTrue(state.isUnfinished)
    }

    @Test
    fun `a pending marker opens straight into finish deleting`() = runTest {
        profiles.pendingDeletion += uid

        val (vm, seen) = revisit()

        assertEquals(DeleteAccountStep.FAILED, vm.uiState.value.step)
        assertTrue(vm.uiState.value.profileDeleted)
        assertTrue(vm.uiState.value.isUnfinished)
        assertFalse(vm.uiState.value.reauthenticated)
        assertEquals(SignInProvider.PASSWORD, vm.uiState.value.method)
        assertEquals(DeleteAccountViewModel.MSG_RESUME_PENDING, vm.uiState.value.errorMessage)
        // Opening the screen asks for nothing and calls nothing destructive.
        assertTrue(seen.isEmpty())
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(0, auth.deleteAccountCalls)
    }

    /** Profile removed, Auth delete failed, user gave up; now they finish it. */
    @Test
    fun `resuming asks who they are, then deletes only the sign-in`() = runTest {
        profiles.pendingDeletion += uid
        val (vm, seen) = revisit()

        vm.onRetryClicked()
        advanceUntilIdle()
        assertEquals(listOf<DeleteAccountEvent>(DeleteAccountEvent.AskForPassword), seen)

        vm.onPasswordSubmitted("password123")
        advanceUntilIdle()

        assertEquals(1, auth.reauthenticateWithPasswordCalls)
        assertEquals(0, profiles.markDeletionPendingCalls)
        assertEquals(1, auth.deleteAccountCalls)
        // Circle records live outside users/{uid}, so an earlier build's
        // unfinished deletion may have left them: removed before the sign-in.
        assertEquals(1, circles.removeAccountCalls)
        assertEquals(DeleteAccountStep.DONE, vm.uiState.value.step)
        assertEquals(DeleteAccountEvent.NavigateToLogin, seen.last())
    }

    @Test
    fun `the row resumes a pending deletion instead of re-confirming`() = runTest {
        profiles.pendingDeletion += uid
        val (vm, seen) = revisit()

        vm.onDeleteAccountClicked()
        advanceUntilIdle()

        assertFalse(DeleteAccountEvent.ShowConfirmation in seen)
        assertEquals(listOf<DeleteAccountEvent>(DeleteAccountEvent.AskForPassword), seen)
    }

    @Test
    fun `a google account resuming goes back through the chooser`() = runTest {
        profiles.pendingDeletion += uid
        val (vm, seen) = revisit(providers = setOf(SignInProvider.GOOGLE))

        vm.onRetryClicked()
        advanceUntilIdle()
        vm.onGoogleIdToken("token-2")
        advanceUntilIdle()

        assertEquals(DeleteAccountEvent.RequestGoogleIdToken, seen.first())
        assertEquals("token-2", auth.lastReauthGoogleIdToken)
        assertEquals(DeleteAccountStep.DONE, vm.uiState.value.step)
    }

    /** Offline on the second attempt: still unfinished, still resumable, nothing undone. */
    @Test
    fun `resuming offline leaves the deletion waiting`() = runTest {
        profiles.pendingDeletion += uid
        auth.deleteAccountResult = Result.failure(AuthError.Network)
        val (vm, _) = revisit()

        vm.onRetryClicked()
        vm.onPasswordSubmitted("password123")
        advanceUntilIdle()

        assertEquals(DeleteAccountStep.FAILED, vm.uiState.value.step)
        assertEquals(
            DeleteAccountViewModel.MSG_NO_CONNECTION_UNFINISHED,
            vm.uiState.value.errorMessage
        )
        assertTrue(vm.uiState.value.isUnfinished)
        assertTrue(uid in profiles.pendingDeletion)
    }

    /** Firebase wants a fresher login: the prompt again, then it finishes. */
    @Test
    fun `resuming that needs a fresher login asks again and then finishes`() = runTest {
        profiles.pendingDeletion += uid
        auth.deleteAccountResult = Result.failure(AuthError.RequiresRecentLogin)
        val (vm, seen) = revisit()

        vm.onRetryClicked()
        vm.onPasswordSubmitted("password123")
        advanceUntilIdle()
        assertEquals(DeleteAccountViewModel.MSG_NEEDS_RECENT_LOGIN, vm.uiState.value.errorMessage)

        seen.clear()
        auth.deleteAccountResult = Result.success(Unit)
        vm.onRetryClicked()
        advanceUntilIdle()
        assertEquals(listOf<DeleteAccountEvent>(DeleteAccountEvent.AskForPassword), seen)

        vm.onPasswordSubmitted("password123")
        advanceUntilIdle()

        assertEquals(2, auth.reauthenticateWithPasswordCalls)
        assertEquals(2, auth.deleteAccountCalls)
        assertEquals(DeleteAccountStep.DONE, vm.uiState.value.step)
    }

    @Test
    fun `a failed marker read leaves the screen as it was`() = runTest {
        profiles.profileStateResult = Result.failure(AuthError.Network)

        val (vm, seen) = revisit()

        assertEquals(DeleteAccountStep.IDLE, vm.uiState.value.step)
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun `another account's marker does not touch this one`() = runTest {
        profiles.pendingDeletion += "uid-somebody-else"

        val (vm, _) = revisit()

        assertEquals(DeleteAccountStep.IDLE, vm.uiState.value.step)
        assertFalse(vm.uiState.value.profileDeleted)
    }

    @Test
    fun `log out from an unfinished deletion keeps the marker for next time`() = runTest {
        profiles.pendingDeletion += uid
        val (vm, seen) = revisit()

        vm.onLogOutClicked()
        advanceUntilIdle()

        assertEquals(1, auth.signOutCalls)
        assertEquals(listOf<DeleteAccountEvent>(DeleteAccountEvent.NavigateToLogin), seen)
        assertTrue(uid in profiles.pendingDeletion)
        assertEquals(0, auth.deleteAccountCalls)
    }

    /** Before the data is gone there is nothing half-done to walk away from. */
    @Test
    fun `log out is ignored while nothing has been deleted`() = runTest {
        collectEvents()
        auth.reauthenticateWithPasswordResult = Result.failure(AuthError.InvalidCredentials)
        submitPassword()
        events.clear()

        viewModel.onLogOutClicked()
        advanceUntilIdle()

        assertEquals(0, auth.signOutCalls)
        assertTrue(events.isEmpty())
    }
}
