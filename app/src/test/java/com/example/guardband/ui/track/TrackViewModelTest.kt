package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import com.example.guardband.data.repository.AlertError
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.MainDispatcherRule
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track tab: the band's last known position, the staleness rules and the
 * signal stub. (The avatar left Track on 2026-10-19, and its tests with it.)
 *
 * The clock and the staleness ticker are both injected. The ticker defaults to
 * [emptyFlow] here so nothing fires in the background and each test drives the
 * recompute itself - the production default is an endless `delay` loop, which
 * a test must never be left holding.
 */
class TrackViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /** 2025-10-09T08:53:20Z. Only the differences from it matter. */
    private val t0 = 1_760_000_000_000L

    private class FakeClock(var millis: Long) : Clock {
        override fun nowMillis(): Long = millis
    }

    private fun isoAt(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    /** An alert with SCHEMA.md's shape, stamped at [millis]. */
    private fun reportAt(
        millis: Long,
        type: String = "TRACKING_UPDATE",
        location: Alert.Location? = Alert.Location(10.3157, 123.8854, 8.5),
        battery: Alert.Battery? = Alert.Battery(64, false)
    ) = Alert(
        schemaVersion = "1.0",
        deviceId = "guardband-001",
        type = type,
        timestamp = isoAt(millis),
        location = location,
        battery = battery,
        sequenceId = 1
    )

    private fun viewModel(
        repository: FakeAlertRepository = FakeAlertRepository(),
        clock: Clock = FakeClock(t0),
        ticks: Flow<Unit> = emptyFlow(),
        auth: FakeAuthRepository = FakeAuthRepository(signedIn = true),
        layerPrefs: FakeMapLayerPrefs = FakeMapLayerPrefs()
    ) = TrackViewModel(repository, auth, layerPrefs, clock, ticks)

    // ── The marker's face ─────────────────────────────────────────────────────

    private val photo = "https://lh3.googleusercontent.com/a/abc=s96-c"

    @Test
    fun `the marker shows the signed-in Google user's photo, resized, and their initials`() {
        val auth = FakeAuthRepository(
            signedIn = true,
            providers = setOf(SignInProvider.GOOGLE),
            user = User(id = "u", name = "Ana Reyes", email = "ana@example.com", photoUrl = photo)
        )

        val face = viewModel(auth = auth).uiState.value.markerFace

        assertEquals("https://lh3.googleusercontent.com/a/abc=s288-c", face.photoUrl)
        assertEquals("AR", face.initials)
    }

    @Test
    fun `an email account gets initials and no photo request`() {
        val auth = FakeAuthRepository(
            signedIn = true,
            providers = setOf(SignInProvider.PASSWORD),
            user = User(id = "u", name = "Ana Reyes", email = "ana@example.com", photoUrl = photo)
        )

        val face = viewModel(auth = auth).uiState.value.markerFace

        assertNull(face.photoUrl)
        assertEquals("AR", face.initials)
    }

    @Test
    fun `with no session the face is blank, never a crash`() {
        val face = viewModel(auth = FakeAuthRepository(signedIn = false)).uiState.value.markerFace

        assertEquals(BandMarkerFace(photoUrl = null, initials = ""), face)
    }

    @Test
    fun `a new position carries the same face, so the marker is not redrawn`() = runTest {
        val repository = FakeAlertRepository()
        val vm = viewModel(repository)
        val before = vm.uiState.value.markerFace

        repository.emitLatest(reportAt(t0, location = Alert.Location(1.0, 2.0, 3.0)))
        advanceUntilIdle()
        repository.emitLatest(reportAt(t0 + 60_000L, location = Alert.Location(1.1, 2.1, 3.0)))
        advanceUntilIdle()

        assertEquals(Alert.Location(1.1, 2.1, 3.0), vm.uiState.value.location)
        assertSame(before, vm.uiState.value.markerFace)
    }

    // ── The no-fix state ──────────────────────────────────────────────────────

    @Test
    fun `it starts in the loading state`() {
        val vm = viewModel()

        assertTrue(vm.uiState.value.isLoading)
    }

    @Test
    fun `a band that has never reported is the no-fix state`() = runTest {
        val vm = viewModel(FakeAlertRepository(latest = null))

        val state = vm.uiState.first { !it.isLoading }

        assertFalse(state.hasReported)
        assertFalse(state.hasFix)
        assertNull(state.location)
        assertNull(state.elapsed)
        assertFalse(state.isOnline)
        assertNull(state.errorMessage)
    }

    @Test
    fun `a report with no location is still no fix, but it has reported`() = runTest {
        // The band is talking and cannot see the sky. That reads differently
        // from a band that has never said anything, which is why hasReported
        // is separate from hasFix.
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0, location = null)))

        val state = vm.uiState.first { !it.isLoading }

        assertTrue(state.hasReported)
        assertFalse(state.hasFix)
        assertTrue(state.isOnline)
    }

    // ── Position and retention (D3) ───────────────────────────────────────────

    @Test
    fun `the latest position reaches the state and clears loading`() = runTest {
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0)))

        val state = vm.uiState.first { !it.isLoading }

        assertEquals(Alert.Location(10.3157, 123.8854, 8.5), state.location)
        assertEquals(Alert.Battery(64, false), state.battery)
        assertTrue(state.hasFix)
    }

    @Test
    fun `a later report without a location keeps the last known one`() = runTest {
        val repository = FakeAlertRepository(latest = reportAt(t0))
        val vm = viewModel(repository)

        val first = vm.uiState.first { it.location != null }
        assertEquals(10.3157, first.location!!.lat, 0.0)

        // Stamped 30 s back so the new emission is tellable from the first,
        // whose elapsed was Seconds(0).
        repository.emitLatest(reportAt(t0 - 30_000L, location = null))

        val second = vm.uiState.first { it.elapsed == Elapsed.Seconds(30) }
        assertEquals(10.3157, second.location!!.lat, 0.0)
        assertTrue(second.hasFix)
    }

    @Test
    fun `a later report without a battery keeps the last known one`() = runTest {
        val repository = FakeAlertRepository(latest = reportAt(t0))
        val vm = viewModel(repository)

        vm.uiState.first { it.battery != null }
        repository.emitLatest(reportAt(t0 - 30_000L, battery = null))

        val state = vm.uiState.first { it.elapsed == Elapsed.Seconds(30) }
        assertEquals(Alert.Battery(64, false), state.battery)
    }

    @Test
    fun `a new position replaces the old one`() = runTest {
        val repository = FakeAlertRepository(latest = reportAt(t0))
        val vm = viewModel(repository)

        vm.uiState.first { it.location != null }
        repository.emitLatest(reportAt(t0, location = Alert.Location(1.0, 2.0, 3.0)))

        val state = vm.uiState.first { it.location?.lat == 1.0 }
        assertEquals(Alert.Location(1.0, 2.0, 3.0), state.location)
    }

    @Test
    fun `a deleted latest node clears the position rather than keeping a stale one`() = runTest {
        val repository = FakeAlertRepository(latest = reportAt(t0))
        val vm = viewModel(repository)

        vm.uiState.first { it.location != null }
        repository.emitLatest(null)

        val state = vm.uiState.first { it.location == null }
        assertFalse(state.hasReported)
        assertFalse(state.hasFix)
    }

    // ── Online and offline (D2) ───────────────────────────────────────────────

    @Test
    fun `a fresh report reads as online, with the elapsed time`() = runTest {
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0 - 30_000L)))

        val state = vm.uiState.first { !it.isLoading }

        assertTrue(state.isOnline)
        assertEquals(Elapsed.Seconds(30), state.elapsed)
    }

    @Test
    fun `a report older than the threshold reads as offline`() = runTest {
        val stale = t0 - BandStatus.ONLINE_THRESHOLD_MS - 1000L
        val vm = viewModel(FakeAlertRepository(latest = reportAt(stale)))

        val state = vm.uiState.first { !it.isLoading }

        assertFalse(state.isOnline)
        assertEquals(Elapsed.Minutes(3), state.elapsed)
    }

    @Test
    fun `the badge goes offline on a tick, with no new data at all`() = runTest {
        // The point of the ticker: a band going quiet emits nothing, so without
        // this the badge could never leave "online".
        val clock = FakeClock(t0)
        val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0)), clock, ticks)

        assertTrue(vm.uiState.first { !it.isLoading }.isOnline)

        clock.millis = t0 + BandStatus.ONLINE_THRESHOLD_MS
        ticks.emit(Unit)

        val state = vm.uiState.first { !it.isOnline }
        assertFalse(state.isOnline)
        assertEquals(Elapsed.Minutes(3), state.elapsed)
    }

    @Test
    fun `an unreadable timestamp leaves the staleness unknown rather than guessed`() = runTest {
        val alert = reportAt(t0).copy(timestamp = "not a timestamp")
        val vm = viewModel(FakeAlertRepository(latest = alert))

        val state = vm.uiState.first { !it.isLoading }

        // The position is still worth showing; how fresh it is, we cannot say.
        assertTrue(state.hasFix)
        assertNull(state.elapsed)
        assertFalse(state.isOnline)
    }

    // ── The re-centre button (D4) ─────────────────────────────────────────────
    // The camera move itself is the Fragment's; the ViewModel only says whether
    // there is a last known position to go back to.

    @Test
    fun `re-centre is disabled until there is a fix`() = runTest {
        val vm = viewModel(FakeAlertRepository(latest = null))

        assertFalse(vm.uiState.first { !it.isLoading }.navigateEnabled)
    }

    @Test
    fun `re-centre is enabled once there is a fix`() = runTest {
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0)))

        assertTrue(vm.uiState.first { it.hasFix && it.locatedLoaded }.navigateEnabled)
    }

    @Test
    fun `re-centre is enabled for a quiet band's fix too, which the map now shows`() = runTest {
        // Since 2026-12-11 (notice 1.7) the face stands at the last known position.
        val vm = viewModel(FakeAlertRepository(latest = reportAt(t0, type = "CHECKIN")))

        val state = vm.uiState.first { it.hasFix && it.locatedLoaded }
        assertFalse(state.mapActive)
        assertTrue(state.navigateEnabled)
    }

    // ── The signal stub (2026-12-07; the check-in pill before) ────────────────

    @Test
    fun `the stub starts loading`() {
        assertEquals(TrackSignal.Loading, viewModel().uiState.value.signal)
    }

    @Test
    fun `alerts still loading keep the stub loading`() {
        val vm = viewModel()

        vm.onAlertsChanged(emptyList(), loaded = false)

        assertEquals(TrackSignal.Loading, vm.uiState.value.signal)
    }

    @Test
    fun `no alert in the window reads as none`() {
        val vm = viewModel()

        vm.onAlertsChanged(emptyList())

        assertEquals(TrackSignal.None, vm.uiState.value.signal)
    }

    @Test
    fun `a failed read with nothing to show is unavailable`() {
        val vm = viewModel()

        vm.onAlertsChanged(emptyList(), failed = true)

        assertEquals(TrackSignal.Unavailable, vm.uiState.value.signal)
    }

    @Test
    fun `the stub shows the newest alert that is not a tracking update`() {
        val vm = viewModel(clock = FakeClock(t0))
        val panic = reportAt(t0 - 2 * 60_000L, type = "PANIC").copy(sequenceId = 4)
        val checkIn = reportAt(t0 - 10 * 60_000L, type = "CHECKIN").copy(sequenceId = 3)
        val tracking = reportAt(t0 - 60_000L).copy(sequenceId = 5)

        vm.onAlertsChanged(listOf(checkIn, tracking, panic))

        assertEquals(TrackSignal.Latest(panic, Elapsed.Minutes(2)), vm.uiState.value.signal)
    }

    @Test
    fun `a check-in after a panic takes the stub`() {
        val vm = viewModel(clock = FakeClock(t0))
        val panic = reportAt(t0 - 20 * 60_000L, type = "PANIC").copy(sequenceId = 3)
        val checkIn = reportAt(t0, type = "CHECKIN").copy(sequenceId = 4)

        vm.onAlertsChanged(listOf(panic, checkIn))

        val signal = vm.uiState.value.signal as TrackSignal.Latest
        assertEquals(checkIn, signal.alert)
        assertEquals(AlertType.CHECKIN, signal.type)
        assertEquals(Elapsed.Seconds(0), signal.elapsed)
    }

    @Test
    fun `a failed read keeps showing the alerts it still has`() {
        val vm = viewModel(clock = FakeClock(t0))
        val checkIn = reportAt(t0, type = "CHECKIN")

        vm.onAlertsChanged(listOf(checkIn), failed = true)

        assertEquals(TrackSignal.Latest(checkIn, Elapsed.Seconds(0)), vm.uiState.value.signal)
    }

    @Test
    fun `an unreadable timestamp is shown with no age`() {
        val vm = viewModel()
        val checkIn = reportAt(t0, type = "CHECKIN").copy(timestamp = "not a timestamp")

        vm.onAlertsChanged(listOf(checkIn))

        assertEquals(TrackSignal.Latest(checkIn, null), vm.uiState.value.signal)
    }

    @Test
    fun `an unknown type still takes the stub, as Unknown alert`() {
        val vm = viewModel(clock = FakeClock(t0))
        val odd = reportAt(t0, type = "FALL_DETECTED")

        vm.onAlertsChanged(listOf(odd))

        val signal = vm.uiState.value.signal as TrackSignal.Latest
        assertNull(signal.type)
    }

    @Test
    fun `the stub ages on the ticker, with no new data`() = runTest {
        val clock = FakeClock(t0)
        val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val vm = viewModel(clock = clock, ticks = ticks)
        val checkIn = reportAt(t0, type = "CHECKIN")
        vm.onAlertsChanged(listOf(checkIn))
        advanceUntilIdle()

        clock.millis = t0 + 5 * 60_000L
        ticks.emit(Unit)
        assertEquals(
            TrackSignal.Latest(checkIn, Elapsed.Minutes(5)),
            vm.uiState.first { it.signal == TrackSignal.Latest(checkIn, Elapsed.Minutes(5)) }.signal
        )

        clock.millis = t0 + 2 * 60 * 60_000L
        ticks.emit(Unit)
        assertEquals(
            TrackSignal.Latest(checkIn, Elapsed.Hours(2)),
            vm.uiState.first { it.signal == TrackSignal.Latest(checkIn, Elapsed.Hours(2)) }.signal
        )
    }

    @Test
    fun `the stub does not touch the band status`() = runTest {
        val repository = FakeAlertRepository(latest = null)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onAlertsChanged(listOf(reportAt(t0, type = "CHECKIN")))

        assertFalse(vm.uiState.value.hasReported)
        assertNull(vm.uiState.value.location)
    }

    // Recentring is deliberately not here: D4 makes it the map's own business,
    // so it lives in TrackFragment and has no ViewModel surface to test.

    @Test
    fun `the selected layer defaults to Auto`() = runTest {
        assertEquals(MapLayer.AUTO, viewModel().uiState.value.selectedLayer)
    }

    @Test
    fun `selecting a layer records it and leaves everything else untouched`() = runTest {
        val vm = viewModel()
        val before = vm.uiState.value

        vm.onLayerSelected(MapLayer.SATELLITE)

        val after = vm.uiState.value
        assertEquals(MapLayer.SATELLITE, after.selectedLayer)
        // The choice is the only thing that changes: position, staleness, the
        // signal stub and the marker face all carry through.
        assertEquals(before.location, after.location)
        assertEquals(before.isOnline, after.isOnline)
        assertEquals(before.elapsed, after.elapsed)
        assertEquals(before.signal, after.signal)
        assertEquals(before.markerFace, after.markerFace)
    }

    @Test
    fun `selecting the same layer again does nothing`() = runTest {
        val prefs = FakeMapLayerPrefs()
        val vm = viewModel(layerPrefs = prefs)

        vm.onLayerSelected(MapLayer.AUTO)

        assertEquals(MapLayer.AUTO, vm.uiState.value.selectedLayer)
        assertEquals(0, prefs.writes)
    }

    @Test
    fun `the map opens on the saved layer`() = runTest {
        val vm = viewModel(layerPrefs = FakeMapLayerPrefs(initial = MapLayer.SATELLITE))

        assertEquals(MapLayer.SATELLITE, vm.uiState.value.selectedLayer)
    }

    @Test
    fun `selecting a layer saves it`() = runTest {
        val prefs = FakeMapLayerPrefs()
        val vm = viewModel(layerPrefs = prefs)

        vm.onLayerSelected(MapLayer.STREET)

        assertEquals(MapLayer.STREET, prefs.layer)
        assertEquals(1, prefs.writes)
    }

    @Test
    fun `a new screen after a layer change opens on that layer`() = runTest {
        val prefs = FakeMapLayerPrefs()
        viewModel(layerPrefs = prefs).onLayerSelected(MapLayer.SATELLITE)

        assertEquals(MapLayer.SATELLITE, viewModel(layerPrefs = prefs).uiState.value.selectedLayer)
    }

    @Test
    fun `a stored layer name this build does not know falls back to Auto`() {
        assertEquals(MapLayer.AUTO, MapLayerPrefs.fromStored("TERRAIN"))
        assertEquals(MapLayer.AUTO, MapLayerPrefs.fromStored(null))
        MapLayer.entries.forEach { assertEquals(it, MapLayerPrefs.fromStored(it.name)) }
    }

    @Test
    fun `each layer is selectable`() = runTest {
        val vm = viewModel()

        MapLayer.entries.forEach { layer ->
            vm.onLayerSelected(layer)
            assertEquals(layer, vm.uiState.value.selectedLayer)
        }
    }

    // ── Failures ──────────────────────────────────────────────────────────────

    @Test
    fun `a failure with nothing on screen becomes the error state`() = runTest {
        val repository = FakeAlertRepository()
        repository.failLatest(AlertError.Network)
        val vm = viewModel(repository)

        val state = vm.uiState.first { it.errorMessage != null }

        assertEquals(TrackViewModel.MSG_NETWORK, state.errorMessage)
        assertFalse(state.isLoading)
    }

    @Test
    fun `each alert error gets its own wording`() = runTest {
        val cases = listOf(
            AlertError.Network to TrackViewModel.MSG_NETWORK,
            AlertError.PermissionDenied to TrackViewModel.MSG_PERMISSION_DENIED,
            AlertError.NotSignedIn to TrackViewModel.MSG_NOT_SIGNED_IN,
            AlertError.ParseFailure to TrackViewModel.MSG_UNREADABLE,
            AlertError.NoBand to TrackViewModel.MSG_NO_BAND,
            AlertError.Unknown(code = null) to TrackViewModel.MSG_LOAD_FAILED
        )

        for ((error, expected) in cases) {
            val repository = FakeAlertRepository()
            repository.failLatest(error)
            val vm = viewModel(repository)

            assertEquals(expected, vm.uiState.first { it.errorMessage != null }.errorMessage)
        }
    }

    @Test
    fun `a failure with a position on screen keeps it and reports an event`() = runTest {
        val repository = FakeAlertRepository(latest = reportAt(t0))
        val vm = viewModel(repository)
        vm.uiState.first { it.hasFix }

        repository.failLatest(AlertError.Network)

        assertEquals(
            TrackViewModel.MSG_NETWORK,
            (vm.events.first() as TrackEvent.ShowMessage).text
        )
        // The last known position outlives the failed read.
        assertTrue(vm.uiState.value.hasFix)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `retry puts the screen back into loading and re-subscribes`() = runTest {
        val repository = FakeAlertRepository()
        repository.failLatest(AlertError.Network)
        val vm = viewModel(repository)
        vm.uiState.first { it.errorMessage != null }

        vm.onRetryClicked()

        // Synchronous: the state flips before the new subscription is made.
        assertTrue(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.errorMessage)

        // The replaying fake re-delivers the failure to the new collector,
        // which is how we know the re-subscribe actually happened.
        vm.uiState.first { it.errorMessage != null }
        assertEquals(2, repository.latestSubscriptions)
    }
}
