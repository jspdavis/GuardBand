package com.example.guardband.ui.incident

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.model.Alert
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertHistory
import com.example.guardband.data.repository.PlaceLookup
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.FakePlaceRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.track.Clock
import com.example.guardband.ui.track.Elapsed
import com.example.guardband.ui.track.MapLayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
 * The Incident view's state: the summary, the "no tracking updates yet"
 * state, errors, the place name, aging, and that its read is its own and goes
 * away with it.
 *
 * Every ViewModel is built inside its test; the ticker is empty or driven by
 * hand, never a `delay` loop.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IncidentViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /** 2025-10-09T08:53:20Z. */
    private val t0 = 1_760_000_000_000L
    private val minute = 60_000L

    private class FakeClock(var millis: Long) : Clock {
        override fun nowMillis(): Long = millis
    }

    private fun isoAt(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun spot(index: Int) = Alert.Location(10.3157 + index * 0.0001, 123.8854, 8.5)

    private fun alert(sequenceId: Long, type: String, millis: Long, battery: Int = 70) = Alert(
        schemaVersion = "1.0",
        deviceId = "guardband-001",
        type = type,
        timestamp = isoAt(millis),
        location = spot(sequenceId.toInt()),
        battery = Alert.Battery(battery, false),
        sequenceId = sequenceId
    )

    /** What the read returns: newest first, as the repository gives it. */
    private fun history(vararg alerts: Alert) = AlertHistory(
        alerts = alerts.sortedByDescending { it.sequenceId },
        rawCount = alerts.size,
        malformedCount = 0
    )

    /** The panic, 10 minutes before [t0]. */
    private val panic get() = alert(10, "PANIC", t0 - 10 * minute, battery = 70)

    private fun viewModel(
        repository: FakeAlertRepository = FakeAlertRepository(),
        places: FakePlaceRepository = FakePlaceRepository(),
        clock: Clock = FakeClock(t0),
        ticks: Flow<Unit> = emptyFlow(),
        layer: MapLayer = MapLayer.AUTO
    ) = IncidentViewModel(10, repository, FakeMapLayerPrefs(layer), places, clock, ticks)

    // ── Summary ───────────────────────────────────────────────────────────────

    @Test
    fun `the summary has the panic's time, place, the latest battery and the updates`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.emitIncident(
            history(
                panic,
                alert(11, "TRACKING_UPDATE", t0 - 9 * minute, battery = 68),
                alert(12, "TRACKING_UPDATE", t0 - 2 * minute, battery = 66)
            )
        )
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.errorMessage)
        assertEquals(10L, state.incident?.panic?.sequenceId)
        assertEquals(Elapsed.Minutes(10), state.panicElapsed)
        assertEquals(FakePlaceRepository.CEBU_LABEL, state.placeName)
        assertEquals(Alert.Battery(66, false), state.incident?.latestBattery)
        assertEquals(2, state.updateCount)
        assertEquals(12L, state.latestUpdate?.sequenceId)
        assertEquals(Elapsed.Minutes(2), state.latestUpdateElapsed)
        assertFalse(state.showsNoUpdates)
        assertEquals(listOf(spot(10), spot(11), spot(12)), state.incident?.path)
    }

    @Test
    fun `it reads its own panic onwards, and nothing from the alert screens' window`() = runTest {
        val repository = FakeAlertRepository()
        viewModel(repository)
        advanceUntilIdle()

        assertEquals(listOf(10L), repository.requestedIncidents)
        assertEquals(0, repository.historySubscriptions)
    }

    @Test
    fun `it opens on the base map Track last used`() = runTest {
        assertEquals(MapLayer.SATELLITE, viewModel(layer = MapLayer.SATELLITE).uiState.value.layer)
    }

    @Test
    fun `it is loading until the first read`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.incident)
    }

    // ── Empty state ───────────────────────────────────────────────────────────

    @Test
    fun `a panic with no tracking updates says none has arrived`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.emitIncident(history(panic, alert(11, "CHECKIN", t0)))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.showsNoUpdates)
        assertEquals(0, state.updateCount)
        assertNull(state.latestUpdate)
        assertEquals(listOf(spot(10)), state.incident?.path)
        assertEquals(Alert.Battery(70, false), state.incident?.latestBattery)
    }

    @Test
    fun `updates arriving later extend the incident live`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.emitIncident(history(panic))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showsNoUpdates)

        repository.emitIncident(history(panic, alert(11, "TRACKING_UPDATE", t0 - minute)))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showsNoUpdates)
        assertEquals(1, vm.uiState.value.updateCount)
    }

    @Test
    fun `the next panic ends this incident's path`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.emitIncident(
            history(
                panic,
                alert(11, "TRACKING_UPDATE", t0 - 9 * minute),
                alert(12, "PANIC", t0 - 8 * minute),
                alert(13, "TRACKING_UPDATE", t0 - 7 * minute)
            )
        )
        advanceUntilIdle()

        assertEquals(listOf(11L), vm.uiState.value.incident?.trackingUpdates?.map { it.sequenceId })
    }

    // ── Errors ────────────────────────────────────────────────────────────────

    @Test
    fun `a panic no longer in the history says so`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.emitIncident(history(alert(11, "TRACKING_UPDATE", t0)))
        advanceUntilIdle()

        assertNull(vm.uiState.value.incident)
        assertEquals(IncidentViewModel.MSG_NOT_FOUND, vm.uiState.value.errorMessage)
    }

    @Test
    fun `a failed first read is the error view, and retry reads again`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.failIncident(AlertError.Network)
        advanceUntilIdle()

        assertEquals(IncidentViewModel.MSG_NETWORK, vm.uiState.value.errorMessage)

        repository.emitIncident(history(panic))
        vm.onRetryClicked()
        advanceUntilIdle()

        assertNull(vm.uiState.value.errorMessage)
        assertEquals(10L, vm.uiState.value.incident?.panic?.sequenceId)
        assertEquals(listOf(10L, 10L), repository.requestedIncidents)
        assertEquals(1, repository.activeIncidentCollectors)
    }

    @Test
    fun `an account with no band is told so, not that the read failed`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        repository.failIncident(AlertError.NoBand)
        advanceUntilIdle()

        assertEquals(IncidentViewModel.MSG_NO_BAND, vm.uiState.value.errorMessage)
    }

    @Test
    fun `a failure with the path on screen keeps it and says so once`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        val events = mutableListOf<IncidentEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        repository.failIncident(AlertError.Network)
        advanceUntilIdle()

        assertEquals(10L, vm.uiState.value.incident?.panic?.sequenceId)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(listOf(IncidentEvent.ShowMessage(IncidentViewModel.MSG_NETWORK)), events)
    }

    @Test
    fun `a read the rules take away (removed from the Circle) clears the path`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        val events = mutableListOf<IncidentEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        repository.failIncident(AlertError.PermissionDenied)
        advanceUntilIdle()

        assertNull(vm.uiState.value.incident)
        assertEquals(IncidentViewModel.MSG_PERMISSION_DENIED, vm.uiState.value.errorMessage)
        assertTrue(events.isEmpty())
    }

    // ── Place, time, listener ─────────────────────────────────────────────────

    @Test
    fun `the place is asked for once, at the rounded panic point`() = runTest {
        val repository = FakeAlertRepository()
        val places = FakePlaceRepository()
        viewModel(repository, places)
        repository.emitIncident(history(panic))
        advanceUntilIdle()
        repository.emitIncident(history(panic, alert(11, "TRACKING_UPDATE", t0)))
        advanceUntilIdle()

        assertEquals(1, places.asked.size)
    }

    @Test
    fun `with no place name the coordinates stay`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository, FakePlaceRepository { _, _ -> PlaceLookup.NotFound })
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        assertNull(vm.uiState.value.placeName)
    }

    @Test
    fun `the times age on the ticker`() = runTest {
        val repository = FakeAlertRepository()
        val clock = FakeClock(t0)
        val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val vm = viewModel(repository, clock = clock, ticks = ticks)
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        clock.millis = t0 + 2 * 60 * minute
        ticks.emit(Unit)
        advanceUntilIdle()

        assertEquals(Elapsed.Hours(2), vm.uiState.value.panicElapsed)
    }

    @Test
    fun `closing the screen removes its read`() = runTest {
        val repository = FakeAlertRepository()
        val store = ViewModelStore()
        val factory = viewModelFactory { initializer { viewModel(repository) } }
        ViewModelProvider(store, factory)[IncidentViewModel::class.java]
        advanceUntilIdle()
        assertEquals(1, repository.activeIncidentCollectors)

        // What removing the Fragment does, and what Log Out does by finishing the host.
        store.clear()
        advanceUntilIdle()

        assertEquals(0, repository.activeIncidentCollectors)
    }

    // -- Incident status ----------------------------------------------------------

    @Test
    fun `status defaults to ACTIVE before any statuses arrive`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)

        assertEquals(
            com.example.guardband.data.model.AlertStatus.ACTIVE,
            vm.uiState.value.status
        )
    }

    @Test
    fun `status updates to ACKNOWLEDGED when repository emits it for this panic`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        advanceUntilIdle()

        repository.emitStatuses(mapOf(10L to com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED))
        advanceUntilIdle()

        assertEquals(
            com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED,
            vm.uiState.value.status
        )
    }

    @Test
    fun `status for a different sequenceId does not affect this incident`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        advanceUntilIdle()

        repository.emitStatuses(mapOf(99L to com.example.guardband.data.model.AlertStatus.RESOLVED))
        advanceUntilIdle()

        assertEquals(
            com.example.guardband.data.model.AlertStatus.ACTIVE,
            vm.uiState.value.status
        )
    }

    @Test
    fun `onAcknowledge calls repository with ACKNOWLEDGED for this panic`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        advanceUntilIdle()

        vm.onAcknowledge()
        advanceUntilIdle()

        assertEquals(
            listOf(10L to com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED),
            repository.requestedStatusUpdates
        )
    }

    @Test
    fun `onResolve calls repository with RESOLVED for this panic`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        advanceUntilIdle()

        vm.onResolve()
        advanceUntilIdle()

        assertEquals(
            listOf(10L to com.example.guardband.data.model.AlertStatus.RESOLVED),
            repository.requestedStatusUpdates
        )
    }

    @Test
    fun `onUpdateStatus failure sends ShowMessage event`() = runTest {
        val repository = FakeAlertRepository()
        repository.updateStatusResult =
            Result.failure(com.example.guardband.data.repository.AlertError.Network)
        val vm = viewModel(repository)
        advanceUntilIdle()

        vm.onUpdateStatus(com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED)
        advanceUntilIdle()

        val event = vm.events.first()
        assertTrue(event is IncidentEvent.ShowMessage)
        assertEquals(
            IncidentViewModel.MSG_STATUS_UPDATE_FAILED,
            (event as IncidentEvent.ShowMessage).text
        )
    }

    // ── Acknowledge and who is on it (Batch C1) ───────────────────────────────

    private val band = "guardband-001"

    /** The panic's band's Circle: wearer uid-w, primary uid-p, supporting uid-s. */
    private fun withCircle(
        repository: FakeAlertRepository,
        me: String,
        members: List<com.example.guardband.data.model.CircleMember> = listOf(
            com.example.guardband.data.model.CircleMember("uid-w", "Wena Wearer", role = com.example.guardband.data.model.CircleRole.WEARER),
            com.example.guardband.data.model.CircleMember("uid-p", "Pia Cruz"),
            com.example.guardband.data.model.CircleMember("uid-s", "Sam Lee")
        )
    ): IncidentViewModel {
        val circles = com.example.guardband.testing.FakeCircleRepository(currentUid = me)
        circles.circlesFlow.value = Result.success(
            listOf(
                com.example.guardband.data.model.Circle(
                    id = band, ownerUid = "uid-w", ownerName = "Wena Wearer", bandId = band, primaryUids = listOf("uid-p")
                )
            )
        )
        circles.setMembers(band, members)
        val auth = com.example.guardband.testing.FakeAuthRepository(
            signedIn = true, user = com.example.guardband.testing.FakeAuthRepository.DEFAULT_USER.copy(id = me)
        )
        repository.ackUid = me
        return IncidentViewModel(10, repository, FakeMapLayerPrefs(MapLayer.AUTO), FakePlaceRepository(), FakeClock(t0), emptyFlow(), circles, auth)
    }

    @Test
    fun `a supporting guardian acknowledges, is not offered Resolve, and then reads its own name`() = runTest {
        val repository = FakeAlertRepository()
        val vm = withCircle(repository, me = "uid-s")
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        assertEquals(com.example.guardband.ui.alert.PanicViewer.SUPPORTING, vm.uiState.value.viewer)
        assertTrue(vm.uiState.value.showsAcknowledge)
        assertFalse(com.example.guardband.ui.alert.StatusChoice.RESOLVE in vm.uiState.value.statusChoices)

        vm.onAcknowledgeClicked()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(10L), repository.requestedPanicAcks)
        assertTrue("an acknowledgement, not a status write", repository.requestedStatusUpdates.isEmpty())
        assertTrue(state.acknowledgedByMe)
        assertFalse(state.showsAcknowledge)
        assertEquals(com.example.guardband.ui.alert.OnIt("Sam", 0), state.onIt)
        assertEquals(com.example.guardband.data.model.AlertStatus.ACKNOWLEDGED, state.shownStatus)
    }

    @Test
    fun `a primary guardian may resolve, which is a status write with the menu's Acknowledge an acknowledgement`() = runTest {
        val repository = FakeAlertRepository()
        val vm = withCircle(repository, me = "uid-p")
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        assertEquals(com.example.guardband.ui.alert.PanicViewer.PRIMARY, vm.uiState.value.viewer)
        vm.onStatusChoice(com.example.guardband.ui.alert.StatusChoice.RESOLVE)
        vm.onStatusChoice(com.example.guardband.ui.alert.StatusChoice.ACKNOWLEDGE)
        advanceUntilIdle()

        assertEquals(listOf(10L to com.example.guardband.data.model.AlertStatus.RESOLVED), repository.requestedStatusUpdates)
        assertEquals(listOf(10L), repository.requestedPanicAcks)
    }

    @Test
    fun `the wearer has no Acknowledge, and Active and Resolve in the menu`() = runTest {
        val repository = FakeAlertRepository()
        val vm = withCircle(repository, me = "uid-w")
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        assertEquals(com.example.guardband.ui.alert.PanicViewer.WEARER, vm.uiState.value.viewer)
        assertFalse(vm.uiState.value.showsAcknowledge)
        assertEquals(
            listOf(com.example.guardband.ui.alert.StatusChoice.ACTIVE, com.example.guardband.ui.alert.StatusChoice.RESOLVE),
            vm.uiState.value.statusChoices
        )
    }

    @Test
    fun `an acknowledgement by a guardian who has left reads as A guardian`() = runTest {
        val repository = FakeAlertRepository()
        val vm = withCircle(repository, me = "uid-w")
        repository.emitIncident(history(panic))
        repository.acks.value = mapOf(10L to mapOf("uid-gone" to 5L))
        advanceUntilIdle()

        assertEquals(com.example.guardband.ui.alert.OnIt(null, 0), vm.uiState.value.onIt)
    }

    @Test
    fun `a failed Acknowledge says so and lets the button be tried again`() = runTest {
        val repository = FakeAlertRepository()
        repository.acknowledgePanicResult = Result.failure(AlertError.Network)
        val vm = withCircle(repository, me = "uid-s")
        val events = mutableListOf<IncidentEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        repository.emitIncident(history(panic))
        advanceUntilIdle()

        vm.onAcknowledgeClicked()
        advanceUntilIdle()

        assertEquals(listOf<IncidentEvent>(IncidentEvent.ShowMessage(IncidentViewModel.MSG_ACK_FAILED)), events)
        assertFalse(vm.uiState.value.isAcknowledging)
        assertTrue(vm.uiState.value.showsAcknowledge)
    }
}
