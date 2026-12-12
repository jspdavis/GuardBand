package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.model.User
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.testing.FakeContactPromptPrefs
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeCircleSelectionStore
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Track's one-band-at-a-time model (2026-12-06, docs/circles.md): which views
 * it offers, which it opens on, which band the alert screens follow, whose
 * members are listed, and when the map shows (status first).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackViewModelCircleTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val t0 = 1_760_000_000_000L
    private val me = "uid-1"

    private class FakeClock(var millis: Long) : Clock {
        override fun nowMillis(): Long = millis
    }

    private fun isoAt(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun alertAt(
        millis: Long,
        type: String,
        seq: Long,
        deviceId: String = "band-me",
        battery: Alert.Battery? = Alert.Battery(80, false)
    ) = Alert(
        schemaVersion = "1.0",
        deviceId = deviceId,
        type = type,
        timestamp = isoAt(millis),
        location = Alert.Location(10.3, 123.9, 5.0),
        battery = battery,
        sequenceId = seq
    )


    /** The account's own Circle, for its own band. */
    private val owned = Circle(id = "c-own", ownerName = "Me Myself", ownerUid = me, memberCount = 2, bandId = "band-me")

    /** A Circle the account guards: someone else's band. */
    private val guarded = Circle(id = "c-ana", ownerName = "Ana Cruz", ownerUid = "uid-ana", memberCount = 3, bandId = "band-ana")

    private val ana = CircleMember(uid = "uid-ana", displayName = "Ana Reyes", role = CircleRole.WEARER, deviceId = "band-ana")
    private val meAsGuardian = CircleMember(uid = me, displayName = "User A", role = CircleRole.GUARDIAN, isCurrentUser = true)

    private class Setup(
        val vm: TrackViewModel,
        val alerts: FakeAlertRepository,
        val circles: FakeCircleRepository,
        val bands: FakeBandRepository,
        val bandStore: FakeBandSelectionStore,
        val circleStore: FakeCircleSelectionStore,
        val clock: FakeClock,
        val ticks: MutableSharedFlow<Unit>,
        val events: MutableList<TrackEvent>
    )

    private fun TestScope.setUp(
        ownBand: String? = "band-me",
        circles: List<Circle> = listOf(owned, guarded),
        storedView: String? = null,
        storedBand: String? = null,
        latest: Alert? = null,
        promptPrefs: ContactPromptPrefs = FakeContactPromptPrefs(),
        staleAfterMs: Long = TrackViewModel.ACTIVE_WINDOW_MS,
        acknowledgedCapMs: Long = TrackViewModel.ACKNOWLEDGED_CAP_MS
    ): Setup {
        val alerts = FakeAlertRepository(latest = latest)
        val circleRepo = FakeCircleRepository(me, "User A")
        circleRepo.circlesFlow.value = Result.success(circles)
        circleRepo.setMembers(guarded.id, listOf(ana, meAsGuardian))
        val bandRepo = FakeBandRepository(listOfNotNull(ownBand?.let { FakeBandRepository.wearer(it) }))
        val bandStore = FakeBandSelectionStore(storedBand)
        val circleStore = FakeCircleSelectionStore(storedView)
        val clock = FakeClock(t0)
        val ticks = MutableSharedFlow<Unit>()
        val vm = TrackViewModel(
            alerts,
            FakeAuthRepository(signedIn = true, user = User(me, "User A", "a@example.com")),
            FakeMapLayerPrefs(),
            clock = clock,
            staleTicks = ticks,
            bandSelectionStore = bandStore,
            circleRepository = circleRepo,
            circleSelectionStore = circleStore,
            bandRepository = bandRepo,
            contactPromptPrefs = promptPrefs,
            staleAfterMs = staleAfterMs,
            acknowledgedCapMs = acknowledgedCapMs
        )
        val events = mutableListOf<TrackEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()
        return Setup(vm, alerts, circleRepo, bandRepo, bandStore, circleStore, clock, ticks, events)
    }

    // ── Which views, and which one opens ──────────────────────────────────────

    @Test
    fun `the own band comes first, then each Circle guarded, and the own band opens`() = runTest {
        val s = setUp()
        val state = s.vm.uiState.value

        assertEquals(listOf(TrackView.Own("band-me"), TrackView.Guarding(guarded)), state.views)
        assertEquals(TrackView.Own("band-me"), state.selectedView)
        assertEquals("band-me", s.bandStore.selected.value)
        assertTrue(state.viewsResolved)
        assertFalse(state.isViewsLoading)
    }

    @Test
    fun `the own view lists the members of the Circle the account owns`() = runTest {
        val s = setUp()
        s.circles.setMembers(owned.id, listOf(CircleMember(uid = me, displayName = "User A", role = CircleRole.WEARER, isCurrentUser = true)))
        advanceUntilIdle()

        assertEquals(owned.id, s.vm.uiState.value.membersCircleId)
        assertEquals(1, s.vm.uiState.value.circleMembers.size)
        assertEquals(1, s.circles.activeMemberCollectors(owned.id))
        // "You": the own view has no wearer name of its own.
        assertNull(s.vm.uiState.value.wearerName)
    }

    @Test
    fun `picking a guarded Circle follows its band, lists its members and is remembered`() = runTest {
        val s = setUp()

        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()
        val state = s.vm.uiState.value

        assertEquals(TrackView.Guarding(guarded), state.selectedView)
        assertEquals("band-ana", s.bandStore.selected.value)
        assertEquals(guarded.id, s.circleStore.selected.value)
        assertEquals(guarded.id, state.membersCircleId)
        assertEquals(listOf(ana, meAsGuardian), state.circleMembers)
        assertEquals("Ana", state.wearerName) // as others see the wearer: no display name, so the first name (2026-12-12)
        // The marker is the wearer's face, not the viewer's.
        assertEquals("AR", state.markerFace.initials)
        // The owned Circle's members are no longer followed.
        assertEquals(0, s.circles.activeMemberCollectors(owned.id))
        assertEquals(1, s.circles.activeMemberCollectors(guarded.id))
    }

    @Test
    fun `switching band starts the new band's reads from nothing`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "CHECKIN", 4))
        assertTrue(s.vm.uiState.value.hasReported)
        val subscriptionsBefore = s.alerts.latestSubscriptions

        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()

        assertTrue(s.alerts.latestSubscriptions > subscriptionsBefore)
    }

    @Test
    fun `a stored choice still offered reopens on it`() = runTest {
        val s = setUp(storedView = guarded.id)

        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
        assertEquals("band-ana", s.bandStore.selected.value)
    }

    @Test
    fun `leaving the Circle on screen falls back to the own band`() = runTest {
        val s = setUp(storedView = guarded.id)

        s.circles.circlesFlow.value = Result.success(listOf(owned))
        advanceUntilIdle()

        assertEquals(TrackView.Own("band-me"), s.vm.uiState.value.selectedView)
        assertEquals("band-me", s.bandStore.selected.value)
    }

    @Test
    fun `a guardian with no band of their own opens on the first Circle guarded`() = runTest {
        val s = setUp(ownBand = null, circles = listOf(guarded))

        assertEquals(listOf(TrackView.Guarding(guarded)), s.vm.uiState.value.views)
        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
    }

    @Test
    fun `no band and no Circle guarded is the no-band status, not loading`() = runTest {
        val s = setUp(ownBand = null, circles = emptyList())
        val state = s.vm.uiState.value

        assertNull(state.selectedView)
        assertEquals(WearerStatus.NO_BAND, state.wearerStatus)
        assertNull(s.bandStore.selected.value)
        assertNull(state.membersCircleId)
    }

    @Test
    fun `a Circle with no band is not a view`() = runTest {
        val bandless = guarded.copy(id = "c-none", bandId = null)
        val s = setUp(circles = listOf(owned, bandless))

        assertEquals(listOf(TrackView.Own("band-me")), s.vm.uiState.value.views)
    }

    @Test
    fun `an unknown view key changes nothing`() = runTest {
        val s = setUp()

        s.vm.onViewSelected("c-gone")

        assertEquals(TrackView.Own("band-me"), s.vm.uiState.value.selectedView)
        assertNull(s.circleStore.selected.value)
    }

    @Test
    fun `a members read that fails says so and lists nobody`() = runTest {
        val s = setUp()
        s.circles.failMembers(guarded.id, CircleError.Network)

        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()

        assertTrue(s.vm.uiState.value.circleMembers.isEmpty())
        assertEquals(TrackViewModel.MSG_CIRCLE_NETWORK, s.vm.uiState.value.circleMembersError)
        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
    }

    // ── Removed from a Circle (2026-12-07, the device test's 1.1) ─────────────

    private fun anaPanic() = alertAt(t0 - 5 * 60_000L, "PANIC", 8, deviceId = "band-ana")

    @Test
    fun `removal from the Circle on screen drops its view, pins and panic, and forgets the choice`() = runTest {
        val s = setUp(storedView = guarded.id)
        s.vm.onAlertsChanged(listOf(anaPanic()))
        assertTrue(s.vm.uiState.value.mapActive)

        s.circles.circlesFlow.value = Result.success(listOf(owned))
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertEquals(TrackView.Own("band-me"), state.selectedView)
        assertEquals("band-me", s.bandStore.selected.value)
        assertEquals(CircleSelectionStore.PERSONAL_MODE_ID, s.circleStore.selected.value)
        assertNull(state.bandPanic)
        assertFalse(state.mapActive)
        assertTrue(state.alertPins.isEmpty())
        assertEquals(0, s.circles.activeMemberCollectors(guarded.id))
    }

    @Test
    fun `the removed band's alerts handed over again (the 30 s tick) never bring its map back`() = runTest {
        val s = setUp(storedView = guarded.id)
        s.vm.onAlertsChanged(listOf(anaPanic()))
        s.circles.circlesFlow.value = Result.success(listOf(owned))
        advanceUntilIdle()

        // The host's alert list still held the old band's alerts for a moment.
        s.vm.onAlertsChanged(listOf(anaPanic()))
        // And the owner making a new invite changes nothing for a non-member.
        s.circles.circlesFlow.value = Result.success(listOf(owned))
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertNull(state.bandPanic)
        assertFalse(state.panicActive)
        assertFalse(state.mapActive)
        assertTrue(state.alertPins.isEmpty())
    }

    @Test
    fun `a guardian with no band removed from its only Circle lands on the empty state`() = runTest {
        val s = setUp(ownBand = null, circles = listOf(guarded), storedView = guarded.id)
        s.vm.onAlertsChanged(listOf(anaPanic()))

        s.circles.circlesFlow.value = Result.success(emptyList())
        advanceUntilIdle()
        s.vm.onAlertsChanged(listOf(anaPanic()))

        val state = s.vm.uiState.value
        assertNull(state.selectedView)
        assertEquals(WearerStatus.NO_BAND, state.wearerStatus)
        assertNull(s.bandStore.selected.value)
        assertNull(s.circleStore.selected.value)
        assertTrue(state.alertPins.isEmpty())
        assertNull(state.bandPanic)
    }

    // ── Leaving, then rejoining with the same code (2026-12-07) ──────────────

    @Test
    fun `leaving the Circle on screen clears its signal, pins, panic and the face`() = runTest {
        val s = setUp(storedView = guarded.id)
        s.vm.onAlertsChanged(listOf(anaPanic()))
        s.vm.onSignalClicked()
        advanceUntilIdle()
        assertTrue(s.vm.uiState.value.mapActive)
        assertTrue(s.vm.uiState.value.focusedSignal != null)

        assertTrue(s.circles.leaveCircle(guarded.id).isSuccess)
        advanceUntilIdle()
        // The host's list still held the old band's alerts for a moment.
        s.vm.onAlertsChanged(listOf(anaPanic()))

        val state = s.vm.uiState.value
        assertEquals(listOf<TrackView>(TrackView.Own("band-me")), state.views)
        assertEquals(TrackView.Own("band-me"), state.selectedView)
        assertEquals("band-me", s.bandStore.selected.value)
        // The old band's alert is filtered out, never shown as the own band's.
        assertFalse(state.signal is TrackSignal.Latest)
        assertNull(state.focusedSignal)
        assertNull(state.located)
        assertNull(state.bandPanic)
        assertFalse(state.mapActive)
        assertFalse(state.bandOnMap)
        assertTrue(state.alertPins.isEmpty())
        assertTrue(state.mapPins.isEmpty())
        assertEquals(0, s.circles.activeMemberCollectors(guarded.id))
    }

    @Test
    fun `rejoining with the same code offers the Circle once and reads its band afresh`() = runTest {
        val s = setUp(storedView = guarded.id)
        s.vm.onAlertsChanged(listOf(anaPanic()))
        s.vm.onSignalClicked()
        s.circles.leaveCircle(guarded.id)
        advanceUntilIdle()

        // The rejoin: the account's Circle list has it again.
        s.circles.circlesFlow.value = Result.success(listOf(owned, guarded))
        advanceUntilIdle()

        // Offered once, and Track stays where it is until the Circle is picked.
        assertEquals(listOf(TrackView.Own("band-me"), TrackView.Guarding(guarded)), s.vm.uiState.value.views)
        assertEquals(TrackView.Own("band-me"), s.vm.uiState.value.selectedView)

        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()
        val opened = s.vm.uiState.value
        assertEquals("band-ana", s.bandStore.selected.value)
        // Nothing carried over from before leaving: no tapped signal, no pins,
        // no panic until the band's alerts are read again.
        assertEquals(TrackSignal.Loading, opened.signal)
        assertNull(opened.focusedSignal)
        assertNull(opened.bandPanic)
        assertTrue(opened.alertPins.isEmpty())
        assertEquals(listOf(ana, meAsGuardian), opened.circleMembers)
        assertEquals(1, s.circles.activeMemberCollectors(guarded.id))

        // The band's history read again is what shows.
        s.vm.onAlertsChanged(listOf(anaPanic()))
        val state = s.vm.uiState.value
        assertEquals(anaPanic(), state.bandPanic)
        assertEquals(1, state.alertPins.size)
        assertNull(state.focusedSignal)
    }

    @Test
    fun `a members read saying not a member drops the view before the Circle list catches up`() = runTest {
        val s = setUp(storedView = guarded.id)

        s.circles.failMembers(guarded.id, CircleError.NotMember)
        advanceUntilIdle()
        assertEquals(TrackView.Own("band-me"), s.vm.uiState.value.selectedView)
        assertEquals(listOf<TrackView>(TrackView.Own("band-me")), s.vm.uiState.value.views)

        // A stale list that still carries it does not bring it back...
        s.circles.circlesFlow.value = Result.success(listOf(owned, guarded.copy(memberCount = 2)))
        advanceUntilIdle()
        assertEquals(1, s.vm.uiState.value.views.size)

        // ...but once the list has dropped it, a rejoin shows it again.
        s.circles.circlesFlow.value = Result.success(listOf(owned))
        advanceUntilIdle()
        s.circles.setMembers(guarded.id, listOf(ana, meAsGuardian))
        s.circles.circlesFlow.value = Result.success(listOf(owned, guarded))
        advanceUntilIdle()
        assertEquals(2, s.vm.uiState.value.views.size)
    }

    @Test
    fun `a refused latest read clears the retained position instead of keeping it`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "TRACKING_UPDATE", 9))
        assertTrue(s.vm.uiState.value.hasFix)

        s.alerts.failLatest(com.example.guardband.data.repository.AlertError.PermissionDenied)
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertFalse(state.hasFix)
        assertFalse(state.hasReported)
        assertFalse(state.mapActive)
        assertTrue(s.events.none { it is TrackEvent.ShowMessage })
    }

    @Test
    fun `a failed Circles read never forgets the stored view`() = runTest {
        val s = setUp(storedView = guarded.id)

        s.circles.circlesFlow.value = Result.failure(CircleError.Network)
        advanceUntilIdle()

        assertEquals(guarded.id, s.circleStore.selected.value)
    }

    @Test
    fun `pins only ever come from the band on screen`() = runTest {
        val s = setUp()

        s.vm.onAlertsChanged(listOf(anaPanic(), alertAt(t0 - 60_000, "CHECKIN", 3)))

        assertEquals(listOf(3L), s.vm.uiState.value.alertPins.map { it.alert.sequenceId })
        assertNull(s.vm.uiState.value.bandPanic)
    }

    @Test
    fun `a Circles read that fails keeps the views and says so`() = runTest {
        val s = setUp()

        s.circles.circlesFlow.value = Result.failure(CircleError.Network)
        advanceUntilIdle()

        assertEquals(2, s.vm.uiState.value.views.size)
        assertEquals(TrackViewModel.MSG_CIRCLE_NETWORK, s.vm.uiState.value.circlesError)
    }

    // ── Manage and Join ───────────────────────────────────────────────────────

    @Test
    fun `Manage opens the Circle behind the view`() = runTest {
        val s = setUp()

        s.vm.onManageCircleClicked()
        s.vm.onViewSelected(guarded.id)
        s.vm.onManageCircleClicked()
        advanceUntilIdle()

        assertEquals(
            listOf(TrackEvent.OpenCircleOnSafety(owned.id), TrackEvent.OpenCircleOnSafety(guarded.id)),
            s.events.filterIsInstance<TrackEvent.OpenCircleOnSafety>()
        )
    }

    @Test
    fun `Manage does nothing when the own band has no Circle`() = runTest {
        val s = setUp(circles = listOf(guarded))

        s.vm.onManageCircleClicked()
        advanceUntilIdle()

        assertTrue(s.events.none { it is TrackEvent.OpenCircleOnSafety })
    }

    @Test
    fun `the own band offers a Manage for every Circle it owns, and only those`() = runTest {
        val second = owned.copy(id = "c-own-2")
        val s = setUp(circles = listOf(owned, second, guarded))
        assertEquals(listOf(owned, second), s.vm.uiState.value.ownedCircles)
        assertEquals(owned.id, s.vm.uiState.value.ownedCircleId)

        s.vm.onManageOwnedCircleClicked(second.id)
        s.vm.onManageOwnedCircleClicked(guarded.id)
        advanceUntilIdle()

        assertEquals(
            listOf(TrackEvent.OpenCircleOnSafety(second.id)),
            s.events.filterIsInstance<TrackEvent.OpenCircleOnSafety>()
        )
    }

    @Test
    fun `the own band stays on screen when its Circle is deleted`() = runTest {
        val s = setUp()

        s.circles.deleteCircle(owned.id)
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertEquals(TrackView.Own("band-me"), state.selectedView)
        assertTrue(state.ownedCircles.isEmpty())
        assertEquals(WearerStatus.NO_REPORTS, state.wearerStatus)
    }

    @Test
    fun `Join opens the join step`() = runTest {
        val s = setUp(ownBand = null, circles = emptyList())

        s.vm.onJoinCircleClicked()
        advanceUntilIdle()

        assertEquals(listOf<TrackEvent>(TrackEvent.OpenJoinCircle), s.events)
    }

    // ── Status first: when the map shows ──────────────────────────────────────

    @Test
    fun `a quiet band shows no map`() = runTest {
        val s = setUp(latest = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3))
        val state = s.vm.uiState.value

        assertFalse(state.mapActive)
        assertEquals(WearerStatus.QUIET, state.wearerStatus)
    }

    @Test
    fun `a quiet wearer's last position is drawn, faded, but never the pins`() = runTest {
        val checkIn = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
        // Somewhere else, so its pin is not hidden under the face.
        val earlier = alertAt(t0 - 3 * 60 * 60_000L, "CHECKIN", 2)
            .copy(location = Alert.Location(10.4, 124.0, 5.0))
        val s = setUp(latest = checkIn)
        s.vm.onAlertsChanged(listOf(checkIn, earlier))
        val state = s.vm.uiState.value

        // The face stands at the last known position (notice 1.7, 2026-12-11)...
        assertEquals(checkIn.location, state.mapLocation)
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertTrue(state.navigateEnabled)
        // ...but the small alert pins still wait for a panic or tracking session.
        assertTrue(state.alertPins.isNotEmpty())
        assertTrue(state.mapPins.isEmpty())
    }

    @Test
    fun `a tracking session puts the position and pins on the map, and the ticker takes them off`() = runTest {
        val tracking = alertAt(t0 - 60_000, "TRACKING_UPDATE", 9)
        val checkIn = alertAt(t0 - 5 * 60_000L, "CHECKIN", 8)
            .copy(location = Alert.Location(10.4, 124.0, 5.0))
        val s = setUp(latest = tracking)
        s.vm.onAlertsChanged(listOf(tracking, checkIn))
        s.vm.onAlertPinTapped(checkIn)

        var state = s.vm.uiState.value
        assertEquals(tracking.location, state.mapLocation)
        assertEquals(state.alertPins, state.mapPins)
        assertTrue(state.mapPins.isNotEmpty())
        assertEquals(state.pinLabel, state.mapPinLabel)

        s.clock.millis = t0 + 60 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        state = s.vm.uiState.value
        assertFalse(state.mapActive)
        // The face stays where the band was last seen, now stale; the pins go.
        assertEquals(tracking.location, state.mapLocation)
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertTrue(state.mapPins.isEmpty())
        assertNull(state.mapPinLabel)
    }

    @Test
    fun `a band reporting recently, but not tracking, still shows no map`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "CHECKIN", 3))

        assertFalse(s.vm.uiState.value.mapActive)
        assertEquals(WearerStatus.REPORTING, s.vm.uiState.value.wearerStatus)
    }

    @Test
    fun `a tracking update under 30 minutes old opens the map, and the ticker closes it`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "TRACKING_UPDATE", 7))
        assertTrue(s.vm.uiState.value.trackingActive)
        assertTrue(s.vm.uiState.value.mapActive)

        s.clock.millis = t0 + 30 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        assertFalse(s.vm.uiState.value.trackingActive)
        assertFalse(s.vm.uiState.value.mapActive)
    }

    @Test
    fun `a panic under 30 minutes old opens the map and leads the status`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "TRACKING_UPDATE", 9))
        val panic = alertAt(t0 - 5 * 60_000L, "PANIC", 8)

        s.vm.onAlertsChanged(listOf(alertAt(t0 - 60_000, "TRACKING_UPDATE", 9), panic))

        val state = s.vm.uiState.value
        assertTrue(state.panicActive)
        assertTrue(state.mapActive)
        assertEquals(WearerStatus.PANIC, state.wearerStatus)
        assertEquals(panic, state.bandPanic)
    }

    @Test
    fun `an old panic still offers its incident but neither opens the map nor leads`() = runTest {
        val s = setUp(latest = alertAt(t0 - 2 * 60 * 60_000L, "PANIC", 8))
        val panic = alertAt(t0 - 2 * 60 * 60_000L, "PANIC", 8)

        s.vm.onAlertsChanged(listOf(panic))

        val state = s.vm.uiState.value
        assertEquals(panic, state.bandPanic)
        assertFalse(state.panicActive)
        assertFalse(state.mapActive)
        assertEquals(WearerStatus.QUIET, state.wearerStatus)
    }

    @Test
    fun `a band that has never reported says so`() = runTest {
        val s = setUp(latest = null)

        assertEquals(WearerStatus.NO_REPORTS, s.vm.uiState.value.wearerStatus)
        assertFalse(s.vm.uiState.value.mapActive)
    }

    @Test
    fun `switching view drops the previous band's pins and panic`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000, "TRACKING_UPDATE", 9))
        s.vm.onAlertsChanged(listOf(alertAt(t0 - 5 * 60_000L, "PANIC", 8)))
        assertTrue(s.vm.uiState.value.panicActive)

        s.vm.onViewSelected(guarded.id)

        assertNull(s.vm.uiState.value.bandPanic)
        assertFalse(s.vm.uiState.value.panicActive)
        assertTrue(s.vm.uiState.value.alertPins.isEmpty())
    }

    // ── The signal stub: a tap shows it on the map (2026-12-07) ───────────────

    @Test
    fun `no band and no Circle makes the stub the way to Join`() = runTest {
        val s = setUp(ownBand = null, circles = emptyList())
        assertEquals(TrackSignal.NoBand, s.vm.uiState.value.signal)

        s.vm.onSignalClicked()
        advanceUntilIdle()

        assertEquals(listOf<TrackEvent>(TrackEvent.OpenJoinCircle), s.events)
    }

    @Test
    fun `tapping a quiet wearer's check-in puts the face at its place`() = runTest {
        val checkIn = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
            .copy(location = Alert.Location(10.4, 124.0, 5.0))
        val latest = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
        val s = setUp(latest = latest)
        s.vm.onAlertsChanged(listOf(checkIn))
        // Untapped, the face is at the band's last known position.
        assertEquals(latest.location, s.vm.uiState.value.mapLocation)

        s.vm.onSignalClicked()
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertEquals(checkIn, state.focusedSignal)
        assertEquals(checkIn.location, state.mapLocation)
        assertTrue(state.bandOnMap)
        assertTrue(state.navigateEnabled)
        // Only the face: a quiet band's pins stay off the map.
        assertTrue(state.mapPins.isEmpty())
        assertEquals(listOf<TrackEvent>(TrackEvent.ShowBandOnMap), s.events)
    }

    @Test
    fun `tapping a panic during the panic follows the band and offers its incident`() = runTest {
        val tracking = alertAt(t0 - 60_000, "TRACKING_UPDATE", 9)
            .copy(location = Alert.Location(10.5, 124.1, 5.0))
        val panic = alertAt(t0 - 5 * 60_000L, "PANIC", 8)
        val s = setUp(latest = tracking)
        s.vm.onAlertsChanged(listOf(tracking, panic))

        s.vm.onSignalClicked()
        advanceUntilIdle()

        val state = s.vm.uiState.value
        assertEquals(TrackSignal.Latest(panic, Elapsed.Minutes(5)), state.signal)
        // Where the band is now, not where the panic began.
        assertEquals(tracking.location, state.mapLocation)
        // The face's bubble offers View incident from this.
        assertEquals(panic, state.bandPanic)
        assertEquals(listOf<TrackEvent>(TrackEvent.ShowBandOnMap), s.events)
    }

    @Test
    fun `a signal with no location says so and leaves the map empty`() = runTest {
        val checkIn = alertAt(t0 - 60 * 60_000L, "CHECKIN", 3).copy(location = null)
        val s = setUp(latest = checkIn)
        s.vm.onAlertsChanged(listOf(checkIn))

        s.vm.onSignalClicked()
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.focusedSignal)
        assertFalse(s.vm.uiState.value.bandOnMap)
        assertEquals(
            listOf<TrackEvent>(TrackEvent.ShowMessage(TrackViewModel.MSG_SIGNAL_NO_LOCATION)),
            s.events
        )
    }

    @Test
    fun `a newer signal takes the tapped one off the map`() = runTest {
        val old = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
        val s = setUp(latest = old)
        s.vm.onAlertsChanged(listOf(old))
        s.vm.onSignalClicked()
        assertTrue(s.vm.uiState.value.bandOnMap)

        // The same list again (the 30 s tick) keeps it.
        s.vm.onAlertsChanged(listOf(old))
        assertEquals(old, s.vm.uiState.value.focusedSignal)

        s.vm.onAlertsChanged(listOf(old, alertAt(t0 - 60_000L, "LOW_BATTERY", 4)))

        assertNull(s.vm.uiState.value.focusedSignal)
        // Back at the band's last known position.
        assertEquals(old.location, s.vm.uiState.value.mapLocation)
    }

    @Test
    fun `leaving Track or switching band takes the tapped signal off the map`() = runTest {
        val old = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
        val s = setUp(latest = old)
        s.vm.onAlertsChanged(listOf(old))
        s.vm.onSignalClicked()

        s.vm.onTrackHidden()
        assertNull(s.vm.uiState.value.focusedSignal)

        s.vm.onSignalClicked()
        assertEquals(old, s.vm.uiState.value.focusedSignal)
        s.vm.onViewSelected(guarded.id)

        assertNull(s.vm.uiState.value.focusedSignal)
        assertEquals(TrackSignal.Loading, s.vm.uiState.value.signal)
    }

    @Test
    fun `a band chosen elsewhere opens the stored Circle when two show that band`() = runTest {
        val second = guarded.copy(id = "c-ana-2")
        val s = setUp(circles = listOf(owned, guarded, second))
        assertTrue(s.vm.uiState.value.selectedView is TrackView.Own)

        // What HomeViewModel writes for a /join link to a Circle already joined.
        s.circleStore.select(second.id)
        s.bandStore.select("band-ana")
        advanceUntilIdle()

        assertEquals(second.id, s.vm.uiState.value.selectedView?.key)
    }

    // ── The face pin always shows (2026-12-11, feature/track-always-pin) ─────

    private val elsewhere = Alert.Location(10.4, 124.0, 5.0)

    private fun ack(seq: Long) = mapOf(seq to mapOf("uid-g" to 1L))

    @Test
    fun `a quiet band's face stands at its last known position, however old`() = runTest {
        val checkIn = alertAt(t0 - 5 * 24 * 60 * 60_000L, "CHECKIN", 3)
        val s = setUp(latest = checkIn)
        val state = s.vm.uiState.value

        assertEquals(checkIn, state.located)
        assertEquals(checkIn.location, state.mapLocation)
        assertTrue(state.bandOnMap)
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertTrue(state.showStaleLabel)
        assertEquals(Elapsed.Days(5), state.locatedElapsed)
        assertFalse(state.noLocationYet)
    }

    @Test
    fun `a recent located message is live, and the ticker turns it stale at 30 minutes`() = runTest {
        val tracking = alertAt(t0 - 20 * 60_000L, "TRACKING_UPDATE", 9)
        val s = setUp(latest = tracking)
        assertEquals(PinStyle.LIVE, s.vm.uiState.value.pinStyle)
        assertFalse(s.vm.uiState.value.showStaleLabel)

        // 29 min 59 s old: still live.
        s.clock.millis = t0 + 10 * 60_000L - 1_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()
        assertEquals(PinStyle.LIVE, s.vm.uiState.value.pinStyle)

        // Exactly 30 minutes: stale, by the ticker alone, and labelled.
        s.clock.millis = t0 + 10 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()
        val state = s.vm.uiState.value
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertTrue(state.showStaleLabel)
        assertEquals(Elapsed.Minutes(30), state.locatedElapsed)
        // Still on the map, with no upper limit.
        assertEquals(tracking.location, state.mapLocation)
    }

    @Test
    fun `the stale label ages on the ticker`() = runTest {
        val s = setUp(latest = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3))
        assertEquals(Elapsed.Hours(2), s.vm.uiState.value.locatedElapsed)

        s.clock.millis = t0 + 60 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        assertEquals(Elapsed.Hours(3), s.vm.uiState.value.locatedElapsed)
    }

    @Test
    fun `the stale threshold is the one injected (a debug build's 2 minutes)`() = runTest {
        val s = setUp(latest = alertAt(t0 - 3 * 60_000L, "CHECKIN", 3), staleAfterMs = 2 * 60_000L)

        assertEquals(PinStyle.STALE, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `a band that never sent coordinates has no face and says No location yet`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000L, "CHECKIN", 3).copy(location = null))
        val state = s.vm.uiState.value

        assertTrue(state.locatedLoaded)
        assertNull(state.located)
        assertFalse(state.bandOnMap)
        assertTrue(state.noLocationYet)
        assertFalse(state.showStaleLabel)
    }

    @Test
    fun `no band to show is not No location yet`() = runTest {
        val s = setUp(ownBand = null, circles = emptyList())

        assertFalse(s.vm.uiState.value.noLocationYet)
    }

    @Test
    fun `a paged answer puts the face at the older located message`() = runTest {
        val fixless = alertAt(t0 - 60_000L, "TRACKING_UPDATE", 9).copy(location = null)
        val older = alertAt(t0 - 2 * 60_000L, "TRACKING_UPDATE", 8).copy(location = elsewhere)
        val s = setUp(latest = fixless)

        s.alerts.emitLatestLocated(older)
        advanceUntilIdle()

        assertEquals(elsewhere, s.vm.uiState.value.mapLocation)
        assertEquals(PinStyle.LIVE, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `losing the band's read takes the face off`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000L, "CHECKIN", 3))
        assertTrue(s.vm.uiState.value.bandOnMap)

        s.alerts.failLatest(com.example.guardband.data.repository.AlertError.PermissionDenied)
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.located)
        assertFalse(s.vm.uiState.value.bandOnMap)
    }

    @Test
    fun `switching band starts the face afresh`() = runTest {
        val s = setUp(latest = alertAt(t0 - 60_000L, "CHECKIN", 3))
        assertNotNull(s.vm.uiState.value.located)

        s.alerts.emitLatest(null)
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.located)
    }

    @Test
    fun `a tapped signal elsewhere moves the face there, without the stale label`() = runTest {
        val latest = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3)
        val tapped = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 3).copy(location = elsewhere)
        val s = setUp(latest = latest)
        s.vm.onAlertsChanged(listOf(tapped))
        assertTrue(s.vm.uiState.value.showStaleLabel)

        s.vm.onSignalClicked()

        assertEquals(elsewhere, s.vm.uiState.value.mapLocation)
        assertFalse(s.vm.uiState.value.showStaleLabel)
    }

    @Test
    fun `a tapped signal with no location of its own says so and the face stays`() = runTest {
        val fixless = alertAt(t0 - 60_000L, "CHECKIN", 9).copy(location = null)
        val older = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 8).copy(location = elsewhere)
        val s = setUp(latest = fixless)
        s.alerts.emitLatestLocated(older)
        s.vm.onAlertsChanged(listOf(fixless, older))
        advanceUntilIdle()

        s.vm.onSignalClicked()
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.focusedSignal)
        assertEquals(elsewhere, s.vm.uiState.value.mapLocation)
        assertEquals(
            listOf<TrackEvent>(TrackEvent.ShowMessage(TrackViewModel.MSG_SIGNAL_NO_LOCATION)),
            s.events
        )
    }

    // ── Panics: red until acknowledged, never faded ──────────────────────────

    @Test
    fun `an unanswered panic is red however old, and never stale`() = runTest {
        val panic = alertAt(t0 - 3 * 24 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)
        s.vm.onAlertsChanged(listOf(panic))
        val state = s.vm.uiState.value

        assertFalse(state.panicActive)
        assertEquals(PinStyle.PANIC, state.pinStyle)
        assertFalse(state.showStaleLabel)
        assertFalse(state.signalAcknowledged)
    }

    // ── Acknowledged: amber, until resolved, a check-in or the cap (2026-12-11) ──

    @Test
    fun `an acknowledged panic is amber in full colour, labelled, and the stub says so`() = runTest {
        val panic = alertAt(t0 - 3 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8))
        val state = s.vm.uiState.value

        assertEquals(PanicAnswer.ACKNOWLEDGED, state.bandPanicAnswer)
        assertEquals(PinStyle.ACKNOWLEDGED, state.pinStyle)
        // Not grey, not faded, even though the face is 3 hr old.
        assertTrue(state.locatedStale)
        assertFalse(state.showStaleLabel)
        // "Acknowledged · Last seen 3 hr ago".
        assertTrue(state.showAcknowledgedLabel)
        assertEquals(Elapsed.Hours(3), state.locatedElapsed)
        // "Panic acknowledged · 3 hr ago", in amber.
        assertTrue(state.signalAcknowledged)
        assertEquals(PanicAnswer.ACKNOWLEDGED, state.signalPanicAnswer)
        assertEquals(TrackSignal.Latest(panic, Elapsed.Hours(3)), state.signal)
        // "View incident" still offered.
        assertEquals(panic, state.bandPanic)
    }

    @Test
    fun `an acknowledged recent panic is amber too, with its label`() = runTest {
        val panic = alertAt(t0 - 5 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8))

        assertEquals(PinStyle.ACKNOWLEDGED, s.vm.uiState.value.pinStyle)
        assertTrue(s.vm.uiState.value.showAcknowledgedLabel)
    }

    @Test
    fun `an Acknowledged status is amber, Resolved returns to the normal rules, Active stays red`() = runTest {
        val panic = alertAt(t0 - 3 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicStatuses = mapOf(8L to AlertStatus.ACTIVE))
        assertEquals(PinStyle.PANIC, s.vm.uiState.value.pinStyle)

        s.vm.onAlertsChanged(listOf(panic), panicStatuses = mapOf(8L to AlertStatus.ACKNOWLEDGED))
        assertEquals(PinStyle.ACKNOWLEDGED, s.vm.uiState.value.pinStyle)

        s.vm.onAlertsChanged(listOf(panic), panicStatuses = mapOf(8L to AlertStatus.RESOLVED))
        val resolved = s.vm.uiState.value
        assertEquals(PinStyle.STALE, resolved.pinStyle)
        assertTrue(resolved.showStaleLabel)
        assertFalse(resolved.showAcknowledgedLabel)
        // "Panic resolved · 3 hr ago", in green; the incident is still offered.
        assertEquals(PanicAnswer.RESOLVED, resolved.signalPanicAnswer)
        assertFalse(resolved.signalAcknowledged)
        assertEquals(panic, resolved.bandPanic)
    }

    @Test
    fun `a recently resolved panic is live`() = runTest {
        val panic = alertAt(t0 - 5 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8), panicStatuses = mapOf(8L to AlertStatus.RESOLVED))

        // Resolved wins over the acknowledgement.
        assertEquals(PinStyle.LIVE, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `a check-in ends an acknowledged panic`() = runTest {
        val panic = alertAt(t0 - 3 * 60 * 60_000L, "PANIC", 8)
        val checkIn = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 9)
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn, panic), panicAcks = ack(8))
        val state = s.vm.uiState.value

        assertNull(state.bandPanic)
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Hours(2)), state.signal)
    }

    @Test
    fun `an acknowledged panic past the 24 hour cap follows the normal rules`() = runTest {
        val panic = alertAt(t0 - 25 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8))
        val state = s.vm.uiState.value

        assertFalse(state.panicWithinCap)
        assertEquals(PinStyle.STALE, state.pinStyle)
        assertTrue(state.showStaleLabel)
        assertFalse(state.showAcknowledgedLabel)
        // The incident is still the band's latest panic.
        assertEquals(panic, state.bandPanic)
    }

    @Test
    fun `the cap ends the amber on the ticker`() = runTest {
        val panic = alertAt(t0 - (24 * 60 - 1) * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)
        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8))
        assertEquals(PinStyle.ACKNOWLEDGED, s.vm.uiState.value.pinStyle)

        s.clock.millis = t0 + 2 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        assertEquals(PinStyle.STALE, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `the cap is injected, as the debug build's 5 minutes is`() = runTest {
        val panic = alertAt(t0 - 4 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic, acknowledgedCapMs = 5 * 60_000L)
        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(8))
        assertEquals(PinStyle.ACKNOWLEDGED, s.vm.uiState.value.pinStyle)

        s.clock.millis = t0 + 2 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        // 6 minutes old: past the cap, recent enough to be live.
        assertFalse(s.vm.uiState.value.panicWithinCap)
        assertEquals(PinStyle.LIVE, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `the cap never touches an unanswered panic`() = runTest {
        val panic = alertAt(t0 - 25 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic))

        assertFalse(s.vm.uiState.value.panicWithinCap)
        assertEquals(PinStyle.PANIC, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `another panic's acknowledgement does not answer this one`() = runTest {
        val panic = alertAt(t0 - 3 * 60 * 60_000L, "PANIC", 8)
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic), panicAcks = ack(7))

        assertEquals(PinStyle.PANIC, s.vm.uiState.value.pinStyle)
    }

    @Test
    fun `a check-in after the panic ends it, so the pin follows the normal rules`() = runTest {
        val panic = alertAt(t0 - 3 * 60 * 60_000L, "PANIC", 8)
        val checkIn = alertAt(t0 - 2 * 60 * 60_000L, "CHECKIN", 9)
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn, panic))

        assertNull(s.vm.uiState.value.bandPanic)
        assertEquals(PinStyle.STALE, s.vm.uiState.value.pinStyle)
    }

    // ── The stub's second line ────────────────────────────────────────────────

    @Test
    fun `the stub shows the last check-in under another signal`() = runTest {
        val checkIn = alertAt(t0 - 3 * 60 * 60_000L, "CHECKIN", 3)
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 4)
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery, checkIn))

        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Hours(3)), s.vm.uiState.value.lastCheckInLine)
    }

    @Test
    fun `a check-in signal needs no last check-in line`() = runTest {
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 3)
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn))

        assertNull(s.vm.uiState.value.lastCheckInLine)
    }

    @Test
    fun `the last check-in line ages on the ticker`() = runTest {
        val checkIn = alertAt(t0 - 60 * 60_000L, "CHECKIN", 3)
        val panic = alertAt(t0 - 60_000L, "PANIC", 4)
        val s = setUp(latest = panic)
        s.vm.onAlertsChanged(listOf(panic, checkIn))

        s.clock.millis = t0 + 2 * 60 * 60_000L
        s.ticks.emit(Unit)
        advanceUntilIdle()

        assertEquals(Elapsed.Hours(3), s.vm.uiState.value.lastCheckInLine?.elapsed)
    }

    // ── Low battery on the stub (2026-12-11) ──────────────────────────────────

    private fun low(percent: Int) = Alert.Battery(percent, false)

    @Test
    fun `a low-battery signal's header carries its level`() = runTest {
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 4, battery = low(15))
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery))
        val state = s.vm.uiState.value

        assertEquals(15, state.signalBatteryPercent)
        // The header says the level, so no battery line under it.
        assertNull(state.signalBatteryLow)
    }

    @Test
    fun `a low-battery signal with no reading falls back to plain Low battery`() = runTest {
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 4, battery = null)
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery))

        assertEquals(TrackSignal.Latest(lowBattery, Elapsed.Minutes(1)), s.vm.uiState.value.signal)
        assertNull(s.vm.uiState.value.signalBatteryPercent)
    }

    @Test
    fun `only a low-battery signal has a header level`() = runTest {
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 4, battery = low(15))
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn))

        assertNull(s.vm.uiState.value.signalBatteryPercent)
    }

    @Test
    fun `a check-in on a low battery keeps its header and adds the battery line`() = runTest {
        val lowBattery = alertAt(t0 - 5 * 60_000L, "LOW_BATTERY", 4, battery = low(15))
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 5, battery = low(15))
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn, lowBattery))
        val state = s.vm.uiState.value

        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Minutes(1)), state.signal)
        assertEquals(low(15), state.signalBatteryLow)
    }

    @Test
    fun `the battery line shows at exactly 20 percent`() = runTest {
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 5, battery = low(20))
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn))

        assertEquals(low(20), s.vm.uiState.value.signalBatteryLow)
    }

    @Test
    fun `no battery line above 20 percent`() = runTest {
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 5, battery = low(21))
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn))

        assertNull(s.vm.uiState.value.signalBatteryLow)
    }

    @Test
    fun `the battery line clears once a report comes in above 20 percent`() = runTest {
        val checkIn = alertAt(t0 - 5 * 60_000L, "CHECKIN", 5, battery = low(15))
        val s = setUp(latest = checkIn)
        s.vm.onAlertsChanged(listOf(checkIn))
        assertEquals(low(15), s.vm.uiState.value.signalBatteryLow)

        val charged = alertAt(t0 - 60_000L, "CHECKIN", 6, battery = low(60))
        s.alerts.emitLatest(charged)
        s.vm.onAlertsChanged(listOf(charged, checkIn))
        advanceUntilIdle()

        assertNull(s.vm.uiState.value.signalBatteryLow)
    }

    @Test
    fun `an unanswered panic on a low battery shows the battery line in place of the last check-in`() = runTest {
        val checkIn = alertAt(t0 - 60 * 60_000L, "CHECKIN", 3)
        val panic = alertAt(t0 - 60_000L, "PANIC", 4, battery = low(12))
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic, checkIn))
        val state = s.vm.uiState.value

        assertEquals(TrackSignal.Latest(panic, Elapsed.Minutes(1)), state.signal)
        assertEquals(low(12), state.signalBatteryLow)
        assertNull(state.lastCheckInLine)
    }

    @Test
    fun `an acknowledged panic on a low battery shows the battery line too`() = runTest {
        val checkIn = alertAt(t0 - 60 * 60_000L, "CHECKIN", 3)
        val panic = alertAt(t0 - 60_000L, "PANIC", 4, battery = low(12))
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic, checkIn), panicAcks = ack(4))
        val state = s.vm.uiState.value

        assertTrue(state.signalAcknowledged)
        assertEquals(low(12), state.signalBatteryLow)
        assertNull(state.lastCheckInLine)
    }

    @Test
    fun `a resolved panic keeps its usual line, low battery or not`() = runTest {
        val checkIn = alertAt(t0 - 60 * 60_000L, "CHECKIN", 3)
        val panic = alertAt(t0 - 60_000L, "PANIC", 4, battery = low(12))
        val s = setUp(latest = panic)

        s.vm.onAlertsChanged(listOf(panic, checkIn), panicStatuses = mapOf(4L to AlertStatus.RESOLVED))
        val state = s.vm.uiState.value

        assertNull(state.signalBatteryLow)
        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Hours(1)), state.lastCheckInLine)
    }

    @Test
    fun `a low-battery alert mid-panic leaves the panic current`() = runTest {
        val panic = alertAt(t0 - 3 * 60_000L, "PANIC", 8)
        val tracking = alertAt(t0 - 2 * 60_000L, "TRACKING_UPDATE", 9)
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 10, battery = low(15))
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery, tracking, panic))
        val state = s.vm.uiState.value

        // The red ring, the stub and "View incident" all stay on the panic.
        assertEquals(panic, state.bandPanic)
        assertEquals(PinStyle.PANIC, state.pinStyle)
        assertEquals(TrackSignal.Latest(panic, Elapsed.Minutes(3)), state.signal)
        assertFalse(state.signalAcknowledged)
        // And the battery goes on the second line.
        assertEquals(low(15), state.signalBatteryLow)
    }

    @Test
    fun `a check-in during an unanswered panic still ends it`() = runTest {
        val panic = alertAt(t0 - 3 * 60_000L, "PANIC", 8)
        val lowBattery = alertAt(t0 - 2 * 60_000L, "LOW_BATTERY", 9, battery = low(15))
        val checkIn = alertAt(t0 - 60_000L, "CHECKIN", 10, battery = low(15))
        val s = setUp(latest = checkIn)

        s.vm.onAlertsChanged(listOf(checkIn, lowBattery, panic))
        val state = s.vm.uiState.value

        assertNull(state.bandPanic)
        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Minutes(1)), state.signal)
        assertEquals(low(15), state.signalBatteryLow)
    }

    @Test
    fun `a low-battery alert after an acknowledged panic leaves the stub on the panic`() = runTest {
        val panic = alertAt(t0 - 3 * 60_000L, "PANIC", 8)
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 9, battery = low(15))
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery, panic), panicAcks = ack(8))
        val state = s.vm.uiState.value

        // The stub and the amber face agree.
        assertEquals(TrackSignal.Latest(panic, Elapsed.Minutes(3)), state.signal)
        assertTrue(state.signalAcknowledged)
        assertEquals(PinStyle.ACKNOWLEDGED, state.pinStyle)
        assertEquals(low(15), state.signalBatteryLow)
    }

    @Test
    fun `a low-battery alert after a resolved panic is the signal`() = runTest {
        val panic = alertAt(t0 - 3 * 60_000L, "PANIC", 8)
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 9, battery = low(15))
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery, panic), panicStatuses = mapOf(8L to AlertStatus.RESOLVED))
        val state = s.vm.uiState.value

        assertEquals(TrackSignal.Latest(lowBattery, Elapsed.Minutes(1)), state.signal)
        assertEquals(15, state.signalBatteryPercent)
        assertNotEquals(PinStyle.PANIC, state.pinStyle)
        assertNotEquals(PinStyle.ACKNOWLEDGED, state.pinStyle)
    }

    @Test
    fun `a low-battery alert after an acknowledged panic past the cap is the signal`() = runTest {
        val panic = alertAt(t0 - 25 * 60 * 60_000L, "PANIC", 8)
        val lowBattery = alertAt(t0 - 60_000L, "LOW_BATTERY", 9, battery = low(15))
        val s = setUp(latest = lowBattery)

        s.vm.onAlertsChanged(listOf(lowBattery, panic), panicAcks = ack(8))
        val state = s.vm.uiState.value

        assertEquals(TrackSignal.Latest(lowBattery, Elapsed.Minutes(1)), state.signal)
        assertNull(state.signalBatteryLow)
        assertEquals(PinStyle.LIVE, state.pinStyle)
    }

    @Test
    fun `the stub only ever shows the band on screen`() = runTest {
        val s = setUp()

        s.vm.onAlertsChanged(listOf(anaPanic()))

        assertEquals(TrackSignal.None, s.vm.uiState.value.signal)
    }

    // ── "Add an emergency contact" (never a gate) ─────────────────────────────

    @Test
    fun `the prompt shows on the own band once contacts have loaded empty`() = runTest {
        val s = setUp()
        assertFalse(s.vm.uiState.value.showContactPrompt)

        s.vm.onContactsChanged(loaded = true, count = 0)
        assertTrue(s.vm.uiState.value.showContactPrompt)

        s.vm.onContactsChanged(loaded = true, count = 1)
        assertFalse(s.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `a failed or unfinished contacts read is not a missing contact`() = runTest {
        val s = setUp()

        s.vm.onContactsChanged(loaded = false, count = 0)

        assertFalse(s.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `the prompt is the wearer's only, never on a guarded Circle`() = runTest {
        val s = setUp()
        s.vm.onContactsChanged(loaded = true, count = 0)

        s.vm.onViewSelected(guarded.id)

        assertFalse(s.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `dismissing it is remembered for this account`() = runTest {
        val prefs = FakeContactPromptPrefs()
        val s = setUp(promptPrefs = prefs)
        s.vm.onContactsChanged(loaded = true, count = 0)

        s.vm.onContactPromptDismissed()

        assertFalse(s.vm.uiState.value.showContactPrompt)
        assertEquals(setOf(me), prefs.dismissed)
        val again = setUp(promptPrefs = prefs)
        again.vm.onContactsChanged(loaded = true, count = 0)
        assertFalse(again.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `a dismissal lasts until a contact is added, then deleting down to none brings it back`() = runTest {
        val prefs = FakeContactPromptPrefs()
        val s = setUp(promptPrefs = prefs)
        s.vm.onContactsChanged(loaded = true, count = 0)
        s.vm.onContactPromptDismissed()

        s.vm.onContactsChanged(loaded = true, count = 1)
        assertTrue(prefs.dismissed.isEmpty())

        s.vm.onContactsChanged(loaded = true, count = 0)
        assertTrue(s.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `after onboarding's contacts step the prompt waits, until a contact comes and goes`() = runTest {
        // What Skip for now or Continue on onboarding's contacts step leaves behind.
        val prefs = FakeContactPromptPrefs(mutableSetOf(me))
        val s = setUp(promptPrefs = prefs)

        s.vm.onContactsChanged(loaded = true, count = 0)
        assertFalse(s.vm.uiState.value.showContactPrompt)

        s.vm.onContactsChanged(loaded = true, count = 1)
        s.vm.onContactsChanged(loaded = true, count = 0)
        assertTrue(s.vm.uiState.value.showContactPrompt)
    }

    @Test
    fun `a failed contacts read keeps a dismissal`() = runTest {
        val prefs = FakeContactPromptPrefs(mutableSetOf(me))
        val s = setUp(promptPrefs = prefs)

        s.vm.onContactsChanged(loaded = false, count = 0)

        assertEquals(setOf(me), prefs.dismissed)
    }

    @Test
    fun `the stored key is a hash, not the account id`() {
        assertFalse(ContactPromptPrefs.keyFor("uid-secret").contains("uid-secret"))
    }

    // ── A band chosen outside Track (a tapped notification, 2026-12-06) ───────

    @Test
    fun `a band chosen from a notification switches Track to its view and remembers it`() = runTest {
        val s = setUp()

        s.bandStore.select("band-ana")
        advanceUntilIdle()

        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
        assertEquals(guarded.id, s.circleStore.selected.value)
        assertEquals("band-ana", s.bandStore.selected.value)
    }

    @Test
    fun `a band no view has is refused and Track's band written back`() = runTest {
        val s = setUp()

        s.bandStore.select("band-left-behind")
        advanceUntilIdle()

        assertEquals(TrackView.Own("band-me"), s.vm.uiState.value.selectedView)
        assertEquals("band-me", s.bandStore.selected.value)
    }

    @Test
    fun `a band chosen before Track opened wins over the stored view`() = runTest {
        val s = setUp(storedView = com.example.guardband.data.repository.CircleSelectionStore.PERSONAL_MODE_ID, storedBand = "band-ana")

        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
        assertEquals(guarded.id, s.circleStore.selected.value)
    }

    @Test
    fun `a stored band no view has leaves the stored view in charge`() = runTest {
        val s = setUp(storedView = guarded.id, storedBand = "band-gone")

        assertEquals(TrackView.Guarding(guarded), s.vm.uiState.value.selectedView)
        assertEquals("band-ana", s.bandStore.selected.value)
    }

    // ── The sheet per view (2026-12-11, feature/track-sheet-views) ──────────

    @Test
    fun `the own band shows the Circle sheet and offers the invite plus`() = runTest {
        val s = setUp()
        val state = s.vm.uiState.value

        assertTrue(state.isOwnBand)
        assertFalse(state.showProfileSheet)
        assertTrue(state.showInviteButton)
    }

    @Test
    fun `a guarded band shows the profile card and no plus`() = runTest {
        val s = setUp()
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()
        val state = s.vm.uiState.value

        assertFalse(state.isOwnBand)
        assertTrue(state.showProfileSheet)
        assertFalse(state.showInviteButton)
    }

    @Test
    fun `a guardian with no band of its own gets no plus`() = runTest {
        val s = setUp(ownBand = null, circles = listOf(guarded))
        val state = s.vm.uiState.value

        assertEquals(TrackView.Guarding(guarded), state.selectedView)
        assertFalse(state.showInviteButton)
    }

    @Test
    fun `the own band whose Circle is not made yet gets no plus`() = runTest {
        val s = setUp(circles = listOf(guarded))

        assertTrue(s.vm.uiState.value.isOwnBand)
        assertFalse(s.vm.uiState.value.showInviteButton)
    }

    @Test
    fun `the plus opens the invite and creates nothing`() = runTest {
        val s = setUp()

        s.vm.onInviteGuardianClicked()
        advanceUntilIdle()

        assertEquals(listOf<TrackEvent>(TrackEvent.OpenInvite), s.events)
        // No code was made on the way: the invite card's own tap does that.
        assertEquals(0, s.circles.regenerateCalls)
    }

    @Test
    fun `the plus does nothing where it is not offered`() = runTest {
        val s = setUp()
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()

        s.vm.onInviteGuardianClicked()
        advanceUntilIdle()

        assertTrue(s.events.none { it is TrackEvent.OpenInvite })
    }

    @Test
    fun `See members reveals the guarded Circle's strip and hides it again`() = runTest {
        val s = setUp()
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()
        assertFalse(s.vm.uiState.value.showProfileMembers)

        s.vm.onSeeMembersClicked()
        assertTrue(s.vm.uiState.value.showProfileMembers)
        assertEquals(listOf(ana, meAsGuardian), s.vm.uiState.value.circleMembers)

        s.vm.onSeeMembersClicked()
        assertFalse(s.vm.uiState.value.showProfileMembers)
    }

    @Test
    fun `See members does nothing on the own band`() = runTest {
        val s = setUp()

        s.vm.onSeeMembersClicked()

        assertFalse(s.vm.uiState.value.profileMembersShown)
    }

    @Test
    fun `switching band closes the revealed members`() = runTest {
        val s = setUp()
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()
        s.vm.onSeeMembersClicked()

        s.vm.onViewSelected(CircleSelectionStore.PERSONAL_MODE_ID)
        advanceUntilIdle()
        s.vm.onViewSelected(guarded.id)
        advanceUntilIdle()

        assertFalse(s.vm.uiState.value.profileMembersShown)
    }

    @Test
    fun `place names are only taken from the alert screens`() = runTest {
        val s = setUp()
        val names = mapOf("10.3000,123.9000" to "Ayala Ave, Makati")

        s.vm.onAlertsChanged(emptyList(), placeNames = names)

        assertEquals(names, s.vm.uiState.value.placeNames)
    }
}
