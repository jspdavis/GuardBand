package com.example.guardband.ui.home

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertHistory
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeCircleSelectionStore
import com.example.guardband.testing.FakePanicNavStore
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.notifications.PanicAlarmSignals
import com.example.guardband.ui.notifications.PanicKey
import com.example.guardband.ui.track.BandStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Panic auto-navigation (2026-12-12): a guarded band's new panic takes the
 * host to Track on that band, once per panic, never for the account's own
 * band, an answered panic or an old one, and waits while the host is hidden.
 * The rules themselves are [PanicAutoNavTest]'s; these check the wiring.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelPanicNavTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val uid = FakeAuthRepository.DEFAULT_USER.id
    private val profiles = FakeUserProfileRepository().apply {
        recordedConsent[uid] = UserProfileRepository.CONSENT_VERSION
        roles[uid] = UserRole.GUARDIAN
    }
    private val circles = FakeCircleRepository(currentUid = uid)
    private val bandSelection = FakeBandSelectionStore("band-own")
    private val circleSelection = FakeCircleSelectionStore("__personal__")
    private val signals = PanicAlarmSignals()
    private val store = FakePanicNavStore()
    private var now = BandStatus.parseIsoUtcMillis("2026-12-12T10:00:00Z")!!

    private val ana = FakeAlertRepository()
    private val ben = FakeAlertRepository()
    private val own = FakeAlertRepository()
    private val bands = mapOf("band-ana" to ana, "band-ben" to ben, "band-own" to own)

    private class Opened(val vm: HomeViewModel, val events: List<HomeEvent>) {
        val jumps: List<HomeEvent.ShowPanicOnTrack>
            get() = events.filterIsInstance<HomeEvent.ShowPanicOnTrack>()
    }

    private fun TestScope.open(visible: Boolean = true): Opened {
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true),
            profiles,
            circles,
            FakePendingInviteStore(),
            clock = { now },
            bandSelectionStore = bandSelection,
            circleSelectionStore = circleSelection,
            panicSignals = signals,
            alertRepositoryFor = { bands.getValue(it) },
            panicNavStore = store
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        if (visible) vm.onHostStarted()
        advanceUntilIdle()
        return Opened(vm, seen)
    }

    private fun circle(id: String, owner: String = "$id-owner") = Circle(
        id = id,
        ownerUid = owner,
        ownerName = "Wearer $id",
        bandId = id,
        memberCount = 2
    )

    private fun guarding(vararg ids: String) {
        circles.circlesFlow.value = Result.success(ids.map { circle(it) })
    }

    private fun panic(seq: Long, band: String = "band-ana", timestamp: String = "2026-12-12T09:59:30Z") =
        FakeAlertRepository.alert(seq, "PANIC", timestamp = timestamp, deviceId = band)

    private fun alert(seq: Long, type: String, band: String = "band-ana") =
        FakeAlertRepository.alert(seq, type, timestamp = "2026-12-12T09:59:40Z", deviceId = band)

    /** Newest first, as the reads give them. */
    private fun FakeAlertRepository.sent(vararg alerts: Alert) {
        emitHistory(AlertHistory(alerts = alerts.toList(), rawCount = alerts.size))
    }

    @Test
    fun `a new panic on a guarded band jumps to Track on that band, once`() = runTest {
        guarding("band-ana")
        val opened = open()
        assertTrue(opened.jumps.isEmpty())

        ana.sent(panic(5))
        advanceUntilIdle()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), opened.jumps)
        assertEquals("band-ana", bandSelection.selected.value)
        assertEquals("band-ana", circleSelection.selected.value)
        assertTrue(store.isHandled(uid, PanicKey("band-ana", 5)))
    }

    @Test
    fun `the same panic read again does not jump again`() = runTest {
        guarding("band-ana")
        val opened = open()
        ana.sent(panic(5))
        advanceUntilIdle()

        // Tracking, a check-in, low battery: the newest panic is still 5.
        ana.sent(alert(6, "CHECKIN"), panic(5))
        ana.sent(alert(7, "LOW_BATTERY"), alert(6, "CHECKIN"), panic(5))
        advanceUntilIdle()

        assertEquals(1, opened.jumps.size)
    }

    @Test
    fun `a check-in or low battery never jumps`() = runTest {
        guarding("band-ana")
        val opened = open()

        ana.sent(alert(3, "CHECKIN"))
        ana.sent(alert(4, "LOW_BATTERY"), alert(3, "CHECKIN"))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
        assertEquals("band-own", bandSelection.selected.value)
    }

    @Test
    fun `an old panic read on opening does not jump`() = runTest {
        guarding("band-ana")
        ana.sent(panic(5, timestamp = "2026-12-12T09:40:00Z"))

        val opened = open()

        assertTrue(opened.jumps.isEmpty())
        assertEquals("band-own", bandSelection.selected.value)
    }

    @Test
    fun `opening the app during a live unanswered panic jumps to it`() = runTest {
        guarding("band-ana")
        ana.sent(panic(5, timestamp = "2026-12-12T09:57:00Z"))

        val opened = open()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), opened.jumps)
    }

    @Test
    fun `opening the app during an acknowledged panic does not jump`() = runTest {
        guarding("band-ana")
        ana.sent(panic(5))
        ana.acks.value = mapOf(5L to mapOf("someone" to 1L))

        val opened = open()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `opening the app during a live panic whose answer cannot be read does not jump`() = runTest {
        guarding("band-ana")
        ana.sent(panic(5))
        ana.failStatuses(AlertError.Network)

        val opened = open()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `a new panic whose answer cannot be read still jumps`() = runTest {
        guarding("band-ana")
        val opened = open()
        ana.failStatuses(AlertError.Network)

        ana.sent(panic(5))
        advanceUntilIdle()

        assertEquals(1, opened.jumps.size)
    }

    @Test
    fun `a new panic already resolved does not jump`() = runTest {
        guarding("band-ana")
        val opened = open()
        ana.emitStatuses(mapOf(5L to AlertStatus.RESOLVED))

        ana.sent(panic(5))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `a panic handled before the process died does not jump on the next open`() = runTest {
        guarding("band-ana")
        val first = open()
        ana.sent(panic(5))
        advanceUntilIdle()
        assertEquals(1, first.jumps.size)

        // A new ViewModel, as after process death; the store is on disk.
        val second = open()

        assertTrue(second.jumps.isEmpty())
    }

    @Test
    fun `a panic already opened on this phone does not jump`() = runTest {
        guarding("band-ana")
        val opened = open()
        signals.markOpened(PanicKey("band-ana", 5))

        ana.sent(panic(5))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `the account's own band never jumps`() = runTest {
        // The Circle the account owns is its own band's.
        circles.circlesFlow.value = Result.success(listOf(circle("band-own", owner = uid)))
        val opened = open()

        own.sent(panic(5, band = "band-own"))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
        assertEquals(0, own.historySubscriptions)
    }

    @Test
    fun `a later panic on another band wins`() = runTest {
        guarding("band-ana", "band-ben")
        val opened = open()

        ana.sent(panic(5))
        advanceUntilIdle()
        ben.sent(panic(9, band = "band-ben"))
        advanceUntilIdle()

        assertEquals(
            listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5), HomeEvent.ShowPanicOnTrack("band-ben", 9)),
            opened.jumps
        )
        assertEquals("band-ben", bandSelection.selected.value)
        assertEquals("band-ben", circleSelection.selected.value)
    }

    @Test
    fun `a second panic on the same band jumps again`() = runTest {
        guarding("band-ana")
        val opened = open()

        ana.sent(panic(5))
        advanceUntilIdle()
        ana.sent(panic(8), alert(7, "CHECKIN"), panic(5))
        advanceUntilIdle()

        assertEquals(
            listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5), HomeEvent.ShowPanicOnTrack("band-ana", 8)),
            opened.jumps
        )
    }

    @Test
    fun `a newly read panic over thirty minutes old does not jump`() = runTest {
        guarding("band-ana")
        val opened = open()

        ana.sent(panic(5, timestamp = "2026-12-12T09:20:00Z"))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `a band no longer guarded is not watched`() = runTest {
        guarding("band-ana")
        val opened = open()
        circles.circlesFlow.value = Result.success(emptyList())
        advanceUntilIdle()

        ana.sent(panic(5))
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
        assertEquals(0, ana.activeHistoryCollectors)
    }

    @Test
    fun `the jump closes Track's switcher`() = runTest {
        guarding("band-ana")
        val opened = open()
        opened.vm.onTrackSwitcherOpened()

        ana.sent(panic(5))
        advanceUntilIdle()

        assertFalse(opened.vm.trackSwitcherOpen.value)
    }

    @Test
    fun `while the host is hidden the jump waits, and is made when it is back`() = runTest {
        guarding("band-ana")
        val opened = open()
        opened.vm.onHostStopped()

        ana.sent(panic(5))
        advanceUntilIdle()
        assertTrue(opened.jumps.isEmpty())
        assertEquals("band-own", bandSelection.selected.value)

        opened.vm.onHostStarted()
        advanceUntilIdle()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), opened.jumps)
        assertEquals("band-ana", bandSelection.selected.value)

        // Rotation (stop, start) after it: nothing more.
        opened.vm.onHostStopped()
        opened.vm.onHostStarted()
        advanceUntilIdle()
        assertEquals(1, opened.jumps.size)
    }

    @Test
    fun `a waiting jump is dropped if the panic was answered meanwhile`() = runTest {
        guarding("band-ana")
        val opened = open()
        opened.vm.onHostStopped()
        ana.sent(panic(5))
        advanceUntilIdle()

        ana.emitStatuses(mapOf(5L to AlertStatus.ACKNOWLEDGED))
        opened.vm.onHostStarted()
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `a waiting jump is dropped once the panic is over thirty minutes old`() = runTest {
        guarding("band-ana")
        val opened = open()
        opened.vm.onHostStopped()
        ana.sent(panic(5))
        advanceUntilIdle()

        now += PanicAutoNav.STALE_AFTER_MS
        opened.vm.onHostStarted()
        advanceUntilIdle()

        assertTrue(opened.jumps.isEmpty())
    }

    @Test
    fun `nothing jumps before the gate opens`() = runTest {
        profiles.recordedConsent.remove(uid)
        guarding("band-ana")
        ana.sent(panic(5))

        val opened = open()

        assertTrue(opened.jumps.isEmpty())
        assertEquals(0, ana.historySubscriptions)
    }

    // ── A panic notification's tap ────────────────────────────────────────────

    @Test
    fun `a panic's tap shows Track on its Circle and band, and the watch does not jump for it again`() = runTest {
        guarding("band-ana")
        val opened = open()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana", 5L)
        advanceUntilIdle()
        ana.sent(panic(5))
        advanceUntilIdle()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), opened.jumps)
        assertEquals("band-ana", bandSelection.selected.value)
        assertEquals("band-ana", circleSelection.selected.value)
        assertTrue(PanicKey("band-ana", 5) in signals.opened.value)
        assertTrue(store.isHandled(uid, PanicKey("band-ana", 5)))
    }

    @Test
    fun `a cold start from a panic's tap shows Track once, not twice`() = runTest {
        guarding("band-ana")
        ana.sent(panic(5))
        // The gate reads over the network: the tap arrives before it opens.
        val held = CompletableDeferred<Unit>()
        profiles.readsHeldUntil = held
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true),
            profiles,
            circles,
            FakePendingInviteStore(),
            clock = { now },
            bandSelectionStore = bandSelection,
            circleSelectionStore = circleSelection,
            panicSignals = signals,
            alertRepositoryFor = { bands.getValue(it) },
            panicNavStore = store
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        // The Activity hands the target over in onCreate, before the gate has read anything.
        vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana", 5L)
        vm.onHostStarted()
        runCurrent()
        assertTrue(seen.isEmpty())

        held.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), seen.filterIsInstance<HomeEvent.ShowPanicOnTrack>())
        assertEquals("band-ana", bandSelection.selected.value)
    }

    @Test
    fun `a panic's tap while a jump waits replaces it`() = runTest {
        guarding("band-ana")
        val opened = open()
        opened.vm.onHostStopped()
        ana.sent(panic(5))
        advanceUntilIdle()

        opened.vm.onLaunchTargetRequested(HomeLaunchTarget.TRACK_PANIC, "band-ana", 5L)
        opened.vm.onHostStarted()
        advanceUntilIdle()

        assertEquals(listOf(HomeEvent.ShowPanicOnTrack("band-ana", 5)), opened.jumps)
    }
}
