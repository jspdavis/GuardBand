package com.example.guardband.ui.alert

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertHistory
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Alert logic: D1 (tracking hidden), D2 (latest card from history) and D3
 * (window and cap), the error and retry paths, and the recent slice the Track
 * tab's panel shows from the same instance the history screen reads.
 *
 * No Robolectric: nothing here reaches `android.util.Patterns`, and the
 * timestamp formatting that would need a device lives in [AlertFormatting],
 * not in the ViewModel.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun history(vararg alerts: com.example.guardband.data.model.Alert) =
        AlertHistory(
            alerts = alerts.sortedByDescending { it.sequenceId },
            rawCount = alerts.size,
            malformedCount = 0
        )

    private fun viewModel(repository: FakeAlertRepository) = AlertViewModel(repository)

    // ── Loading to content ────────────────────────────────────────────────────

    @Test
    fun `starts in the loading state`() = runTest {
        val vm = viewModel(FakeAlertRepository())

        assertTrue(vm.uiState.value.isLoading)
    }

    @Test
    fun `the observed history reaches the state and clears loading`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val vm = viewModel(repository)

        val state = vm.uiState.first { !it.isLoading }

        assertEquals(listOf(2L, 1L), state.history.map { it.sequenceId })
        assertNull(state.errorMessage)
        assertNull(state.emptyMessage)
    }

    @Test
    fun `it reads the D3 window`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(listOf(AlertRepository.DEFAULT_HISTORY_WINDOW), repository.requestedLimits)
        // The typed read, which no tracking update counts against (2026-12-11).
        assertEquals(1, repository.observeAlertsSubscriptions)
    }

    // ── D1: tracking updates are hidden ───────────────────────────────────────

    @Test
    fun `tracking updates are hidden from the history list`() = runTest {
        val repository = FakeAlertRepository(
            history(
                alert(1, "PANIC"),
                alert(2, "TRACKING_UPDATE"),
                alert(3, "CHECKIN"),
                alert(4, "TRACKING_UPDATE")
            )
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(listOf(3L, 1L), state.history.map { it.sequenceId })
        assertTrue(state.history.none { it.type == "TRACKING_UPDATE" })
    }

    @Test
    fun `an unknown type is shown rather than hidden`() = runTest {
        // Only TRACKING_UPDATE is filtered; a type from newer firmware stays.
        val repository = FakeAlertRepository(history(alert(1, "FALL_DETECTED")))
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(listOf(1L), state.history.map { it.sequenceId })
    }

    @Test
    fun `the newest report is latest, tracking updates included, for the Device tab`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "PANIC")),
            latest = alert(2, "TRACKING_UPDATE")
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(2L, state.newestReport?.sequenceId)
        // The lists still hide it (D1).
        assertEquals(listOf(1L), state.history.map { it.sequenceId })
    }

    @Test
    fun `no latest means no newest report`() = runTest {
        val state = viewModel(FakeAlertRepository(history())).uiState.first { !it.isLoading }

        assertNull(state.newestReport)
    }

    @Test
    fun `a newer latest moves the newest report on`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")), latest = alert(1, "PANIC"))
        val vm = viewModel(repository)
        advanceUntilIdle()

        repository.emitLatest(alert(5, "TRACKING_UPDATE"))
        advanceUntilIdle()

        assertEquals(5L, vm.uiState.value.newestReport?.sequenceId)
        assertEquals(listOf(1L), vm.uiState.value.history.map { it.sequenceId })
    }

    @Test
    fun `losing the latest read clears everything, as losing the alerts does`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")), latest = alert(2, "TRACKING_UPDATE"))
        val vm = viewModel(repository)
        advanceUntilIdle()

        repository.failLatest(AlertError.PermissionDenied)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.newestReport)
        assertTrue(state.history.isEmpty())
        assertEquals(AlertViewModel.MSG_PERMISSION_DENIED, state.errorMessage)
    }

    @Test
    fun `any other failed latest read keeps the last report`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")), latest = alert(2, "TRACKING_UPDATE"))
        val vm = viewModel(repository)
        advanceUntilIdle()

        repository.failLatest(AlertError.Network)
        advanceUntilIdle()

        assertEquals(2L, vm.uiState.value.newestReport?.sequenceId)
        assertEquals(listOf(1L), vm.uiState.value.history.map { it.sequenceId })
    }

    // ── D2: the latest card comes from history ────────────────────────────────

    @Test
    fun `the latest card is the newest non-tracking alert`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "PANIC"), alert(2, "CHECKIN"), alert(3, "TRACKING_UPDATE"))
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        // Not sequenceId 3: that is the tracking update `latest` would hold.
        assertEquals(2L, state.latest?.sequenceId)
        assertEquals("CHECKIN", state.latest?.type)
    }

    @Test
    fun `a history of nothing but tracking updates leaves no latest card`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "TRACKING_UPDATE"), alert(2, "TRACKING_UPDATE"))
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertNull(state.latest)
    }

    @Test
    fun `the latest card comes from the alerts, and latest only feeds the newest report`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "PANIC")),
            latest = alert(2, "TRACKING_UPDATE")
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        // D2: a tracking update in latest never becomes the card.
        assertEquals(1L, state.latest?.sequenceId)
        // One listener on devices/{id}/latest, for the Device tab (2026-12-11).
        assertEquals(1, repository.latestSubscriptions)
    }

    // ── Unlimited history ──────────────────────────────────────────────────────

    @Test
    fun `the history list is uncapped and shows all alerts`() = runTest {
        val many = (1..80L).map { alert(it, "PANIC") }.toTypedArray()
        val repository = FakeAlertRepository(history(*many))

        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(80, state.history.size)
        assertEquals(80L, state.history.first().sequenceId)
        assertEquals(1L, state.history.last().sequenceId)
    }

    @Test
    fun `the cap counts displayable alerts, not raw entries`() = runTest {
        // 60 raw, half of them tracking: 30 survive, so the cap never bites.
        val mixed = (1..60L)
            .map { alert(it, if (it % 2 == 0L) "TRACKING_UPDATE" else "PANIC") }
            .toTypedArray()
        val repository = FakeAlertRepository(history(*mixed))

        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(30, state.history.size)
    }

    // ── The recent slice (Track's panel) ──────────────────────────────────────

    @Test
    fun `the recent slice is the newest alerts, newest first`() = runTest {
        val many = (1..10L).map { alert(it, "PANIC") }.toTypedArray()
        val state = viewModel(FakeAlertRepository(history(*many))).uiState.first { !it.isLoading }

        assertEquals(AlertViewModel.RECENT_ALERTS_LIMIT, state.recent.size)
        assertEquals(listOf(10L, 9L, 8L), state.recent.map { it.sequenceId })
    }

    @Test
    fun `fewer alerts than the limit are all in the recent slice`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(listOf(2L, 1L), state.recent.map { it.sequenceId })
    }

    @Test
    fun `no alerts leaves the recent slice empty, with the plain empty message`() = runTest {
        val state = viewModel(FakeAlertRepository()).uiState.first { !it.isLoading }

        assertTrue(state.recent.isEmpty())
        assertEquals(AlertViewModel.MSG_EMPTY_NO_ALERTS, state.emptyMessage)
    }

    @Test
    fun `the recent slice hides tracking updates like the history does`() = runTest {
        val repository = FakeAlertRepository(
            history(
                alert(1, "PANIC"),
                alert(2, "CHECKIN"),
                alert(3, "TRACKING_UPDATE"),
                alert(4, "LOW_BATTERY"),
                alert(5, "TRACKING_UPDATE")
            )
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(listOf(4L, 2L, 1L), state.recent.map { it.sequenceId })
    }

    @Test
    fun `the recent slice is the head of the same history list`() = runTest {
        val many = (1..80L).map { alert(it, "PANIC") }.toTypedArray()
        val state = viewModel(FakeAlertRepository(history(*many))).uiState.first { !it.isLoading }

        assertEquals(state.history.take(AlertViewModel.RECENT_ALERTS_LIMIT), state.recent)
    }

    @Test
    fun `a new alert arriving while collecting goes to the top of the recent slice`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "PANIC"), alert(2, "CHECKIN"), alert(3, "LOW_BATTERY"))
        )
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        repository.emitHistory(
            history(alert(1, "PANIC"), alert(2, "CHECKIN"), alert(3, "LOW_BATTERY"), alert(4, "PANIC"))
        )

        val state = vm.uiState.first { it.recent.firstOrNull()?.sequenceId == 4L }
        // The oldest drops off the slice, but stays in the full history.
        assertEquals(listOf(4L, 3L, 2L), state.recent.map { it.sequenceId })
        assertEquals(listOf(4L, 3L, 2L, 1L), state.history.map { it.sequenceId })
        // Still the one subscription: the new alert came down the same listener.
        assertEquals(1, repository.historySubscriptions)
    }

    // ── One instance for both screens ─────────────────────────────────────────

    @Test
    fun `both screens get the same instance from the host's store, with one subscription`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val factory = viewModelFactory { initializer { AlertViewModel(repository) } }
        val hostStore = ViewModelStore()

        // What activityViewModels resolves to from Track and from the history screen.
        val forTrack = ViewModelProvider(hostStore, factory)[AlertViewModel::class.java]
        val forHistory = ViewModelProvider(hostStore, factory)[AlertViewModel::class.java]

        assertSame(forTrack, forHistory)
        val state = forTrack.uiState.first { !it.isLoading }
        assertEquals(state, forHistory.uiState.value)
        assertEquals(1, repository.historySubscriptions)
        assertEquals(1, repository.activeHistoryCollectors)

        // The host going away ends the one subscription, which is what lets
        // the repository's awaitClose remove the RTDB listener.
        hostStore.clear()
        advanceUntilIdle()
        assertEquals(0, repository.activeHistoryCollectors)
    }

    // ── Empty states say which kind of empty ──────────────────────────────────

    @Test
    fun `an empty history says the band has sent nothing`() = runTest {
        val state = viewModel(FakeAlertRepository()).uiState.first { !it.isLoading }

        assertEquals(AlertViewModel.MSG_EMPTY_NO_ALERTS, state.emptyMessage)
        assertTrue(state.history.isEmpty())
        assertNull(state.latest)
    }

    @Test
    fun `no alerts but a latest says the band has only been tracking`() = runTest {
        // The typed read holds no tracking update, so latest is what says the band is not silent.
        val repository = FakeAlertRepository(history(), latest = alert(3, "TRACKING_UPDATE"))
        val vm = viewModel(repository)
        advanceUntilIdle()

        assertEquals(AlertViewModel.MSG_EMPTY_ONLY_TRACKING, vm.uiState.value.emptyMessage)
    }

    @Test
    fun `a window of only tracking updates says so instead of looking silent`() = runTest {
        val repository = FakeAlertRepository(
            history(alert(1, "TRACKING_UPDATE"), alert(2, "TRACKING_UPDATE"))
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(AlertViewModel.MSG_EMPTY_ONLY_TRACKING, state.emptyMessage)
    }

    @Test
    fun `a window that was entirely unreadable says so`() = runTest {
        val repository = FakeAlertRepository(
            AlertHistory(alerts = emptyList(), rawCount = 4, malformedCount = 4)
        )
        val state = viewModel(repository).uiState.first { !it.isLoading }

        assertEquals(AlertViewModel.MSG_EMPTY_UNREADABLE, state.emptyMessage)
    }

    // ── Errors ────────────────────────────────────────────────────────────────

    @Test
    fun `a failure with nothing on screen becomes the error state`() = runTest {
        val repository = FakeAlertRepository()
        repository.failHistory(AlertError.Network)
        val vm = viewModel(repository)

        val state = vm.uiState.first { it.errorMessage != null }

        assertEquals(AlertViewModel.MSG_NETWORK, state.errorMessage)
        assertTrue(!state.isLoading)
    }

    @Test
    fun `each alert error gets its own wording`() = runTest {
        val cases = mapOf(
            AlertError.Network to AlertViewModel.MSG_NETWORK,
            AlertError.PermissionDenied to AlertViewModel.MSG_PERMISSION_DENIED,
            AlertError.NotSignedIn to AlertViewModel.MSG_NOT_SIGNED_IN,
            AlertError.ParseFailure to AlertViewModel.MSG_UNREADABLE,
            AlertError.NoBand to AlertViewModel.MSG_NO_BAND,
            AlertError.Unknown(-9) to AlertViewModel.MSG_LOAD_FAILED
        )

        for ((error, expected) in cases) {
            val repository = FakeAlertRepository()
            repository.failHistory(error)

            val state = viewModel(repository).uiState.first { it.errorMessage != null }

            assertEquals(expected, state.errorMessage)
        }
    }

    @Test
    fun `a failure with content on screen keeps the list and reports an event`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        repository.failHistory(AlertError.Network)

        // Stale incidents are more use than a blank screen, so the list stays
        // and the warning goes out as a one-shot event instead.
        val event = vm.events.first()
        assertEquals(AlertEvent.ShowMessage(AlertViewModel.MSG_NETWORK), event)
        assertEquals(2, vm.uiState.value.history.size)
        assertNull(vm.uiState.value.errorMessage)
    }

    // ── Losing the band (2026-12-07: a removed guardian kept its alerts) ─────

    @Test
    fun `a read the rules take away clears every alert, with no notice on top`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }
        repository.emitStatuses(mapOf(1L to com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED))
        advanceUntilIdle()

        repository.failHistory(AlertError.PermissionDenied)
        repository.failStatuses(AlertError.PermissionDenied)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.history.isEmpty())
        assertTrue(state.recent.isEmpty())
        assertNull(state.latest)
        assertNull(state.newestReport)
        assertTrue(state.statuses.isEmpty())
        assertEquals(AlertViewModel.MSG_PERMISSION_DENIED, state.errorMessage)
    }

    @Test
    fun `no band any more (the last Circle left) clears them too`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        repository.failHistory(AlertError.NoBand)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.history.isEmpty())
        assertEquals(AlertViewModel.MSG_NO_BAND, vm.uiState.value.errorMessage)
    }

    @Test
    fun `rejoining after leaving shows the band's history again from one fresh read`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC"), alert(2, "CHECKIN")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        // Left the band's only Circle: nothing held over.
        repository.failHistory(AlertError.NoBand)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.history.isEmpty())

        // Rejoined: the next read is the band's history as stored now, once
        // each, with the no-band notice gone.
        repository.emitHistory(history(alert(1, "PANIC"), alert(2, "CHECKIN"), alert(3, "CHECKIN")))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(3L, 2L, 1L), state.history.map { it.sequenceId })
        assertEquals(3L, state.latest?.sequenceId)
        assertNull(state.errorMessage)
    }

    @Test
    fun `only those two end access`() {
        assertTrue(AlertError.endsAccess(AlertError.PermissionDenied))
        assertTrue(AlertError.endsAccess(AlertError.NoBand))
        for (other in listOf(AlertError.Network, AlertError.NotSignedIn, AlertError.ParseFailure, AlertError.Unknown(1))) {
            assertTrue("$other", !AlertError.endsAccess(other))
        }
    }

    // ── Retry ─────────────────────────────────────────────────────────────────

    @Test
    fun `retry clears the error and re-subscribes`() = runTest {
        val repository = FakeAlertRepository()
        repository.failHistory(AlertError.Network)
        val vm = viewModel(repository)
        vm.uiState.first { it.errorMessage != null }
        assertEquals(1, repository.historySubscriptions)

        // Retry first, so the good data can only arrive through the *new*
        // subscription rather than through the one that already failed.
        vm.onRetryClicked()
        repository.emitHistory(history(alert(1, "PANIC")))

        val state = vm.uiState.first { !it.isLoading && it.history.isNotEmpty() }

        assertNull(state.errorMessage)
        assertEquals(listOf(1L), state.history.map { it.sequenceId })
        // A second subscription, not a second listener stacked on the first:
        // the old job is cancelled before the new one starts.
        assertEquals(2, repository.historySubscriptions)
    }

    @Test
    fun `retry puts the screen back into loading`() = runTest {
        val repository = FakeAlertRepository()
        repository.failHistory(AlertError.Network)
        val vm = viewModel(repository)
        vm.uiState.first { it.errorMessage != null }

        vm.onRetryClicked()

        assertTrue(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.errorMessage)
    }

    // -- Incident status ----------------------------------------------------------

    @Test
    fun `statuses emitted by the repository reach the ui state`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        repository.emitStatuses(mapOf(1L to com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED))
        advanceUntilIdle()

        assertEquals(
            com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED,
            vm.uiState.value.statuses[1L]
        )
    }

    @Test
    fun `onAcknowledge calls repository with ACKNOWLEDGED status`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onAcknowledge(1L)
        advanceUntilIdle()

        assertEquals(
            listOf(1L to com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED),
            repository.requestedStatusUpdates
        )
    }

    @Test
    fun `onResolve calls repository with RESOLVED status`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onResolve(1L)
        advanceUntilIdle()

        assertEquals(
            listOf(1L to com.example.guardband.data.model.AlertStatus.RESOLVED),
            repository.requestedStatusUpdates
        )
    }

    @Test
    fun `onUpdateStatus failure sends ShowMessage event`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        repository.updateStatusResult =
            Result.failure(com.example.guardband.data.repository.AlertError.Network)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onUpdateStatus(1L, com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED)
        advanceUntilIdle()

        val event = vm.events.first()
        assertTrue(event is AlertEvent.ShowMessage)
        assertEquals(
            AlertViewModel.MSG_STATUS_UPDATE_FAILED,
            (event as AlertEvent.ShowMessage).text
        )
    }

    // ── Batch C1: the viewer, the menu's Acknowledge, the chip ────────────────

    private fun circleFor(me: String, primaries: List<String>): Pair<com.example.guardband.testing.FakeCircleRepository, com.example.guardband.testing.FakeAuthRepository> {
        val circles = com.example.guardband.testing.FakeCircleRepository(currentUid = me)
        circles.circlesFlow.value = Result.success(
            listOf(com.example.guardband.data.model.Circle(id = "guardband-001", ownerUid = "uid-w", bandId = "guardband-001", primaryUids = primaries))
        )
        val auth = com.example.guardband.testing.FakeAuthRepository(
            signedIn = true, user = com.example.guardband.testing.FakeAuthRepository.DEFAULT_USER.copy(id = me)
        )
        return circles to auth
    }

    @Test
    fun `a supporting guardian's menu has no Resolve, and its Acknowledge is an acknowledgement`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val (circles, auth) = circleFor("uid-s", primaries = listOf("uid-p"))
        val vm = AlertViewModel(repository, circleRepository = circles, authRepository = auth)
        advanceUntilIdle()

        assertEquals(PanicViewer.SUPPORTING, vm.uiState.value.viewer)
        assertEquals(listOf(StatusChoice.ACTIVE, StatusChoice.ACKNOWLEDGE), vm.uiState.value.statusChoices)

        vm.onStatusChoice(1, StatusChoice.ACKNOWLEDGE)
        advanceUntilIdle()
        assertEquals(listOf(1L), repository.requestedPanicAcks)
        assertTrue(repository.requestedStatusUpdates.isEmpty())
    }

    @Test
    fun `a primary guardian and the wearer keep Resolve`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val (circles, auth) = circleFor("uid-p", primaries = listOf("uid-p"))
        val primary = AlertViewModel(repository, circleRepository = circles, authRepository = auth)
        val (ownCircles, wearerAuth) = circleFor("uid-w", primaries = listOf("uid-p"))
        val wearer = AlertViewModel(repository, circleRepository = ownCircles, authRepository = wearerAuth)
        advanceUntilIdle()

        assertTrue(StatusChoice.RESOLVE in primary.uiState.value.statusChoices)
        assertEquals(listOf(StatusChoice.ACTIVE, StatusChoice.RESOLVE), wearer.uiState.value.statusChoices)
    }

    @Test
    fun `an Active panic someone acknowledged reads Acknowledged on its row`() = runTest {
        val repository = FakeAlertRepository(history(alert(1, "PANIC")))
        val vm = viewModel(repository)
        repository.acks.value = mapOf(1L to mapOf("uid-s" to 3L))
        advanceUntilIdle()

        assertEquals(
            com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED,
            vm.uiState.value.rowsOf(vm.uiState.value.history).single().status
        )
    }
}
