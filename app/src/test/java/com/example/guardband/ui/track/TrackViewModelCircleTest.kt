package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeCircleSelectionStore
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class TrackViewModelCircleTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val t0 = 1_760_000_000_000L

    private class FakeClock(var millis: Long) : Clock {
        override fun nowMillis(): Long = millis
    }

    private fun isoAt(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun alertAt(
        deviceId: String,
        millis: Long,
        lat: Double,
        lng: Double,
        type: String = "TRACKING_UPDATE",
        seq: Long = 1L
    ) = Alert(
        schemaVersion = "1.0",
        deviceId = deviceId,
        type = type,
        timestamp = isoAt(millis),
        location = Alert.Location(lat, lng, 5.0),
        battery = Alert.Battery(80, false),
        sequenceId = seq
    )

    @Test
    fun `creating and joining a Circle validates codes and opens the Circle`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "User A")
        circleRepo.inviteCodes["VALIDABC"] = "circle-ext" to false
        circleRepo.inviteCodes["EXPIRED9"] = "circle-exp" to true
        val store = FakeCircleSelectionStore()
        val vm = TrackViewModel(
            FakeAlertRepository(),
            FakeAuthRepository(signedIn = true, user = User("uid-1", "User A", "a@g.com")),
            FakeMapLayerPrefs(),
            clock = FakeClock(t0),
            staleTicks = MutableSharedFlow(),
            circleRepository = circleRepo,
            circleSelectionStore = store,
            alertRepositoryForBand = { FakeAlertRepository() }
        )
        val events = mutableListOf<TrackEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.createCircle("Family Circle")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.circles.size)
        assertTrue(vm.uiState.value.isCircleMode)
        assertEquals("Family Circle", vm.uiState.value.activeCircle?.name)
        assertTrue(events.any { it is TrackEvent.CircleDialogSucceeded })

        // Invalid format rejected: too short, and the old 6-character length
        vm.joinCircle("AB")
        assertEquals(TrackViewModel.MSG_CIRCLE_CODE_INVALID_FORMAT, vm.uiState.value.circleDialogError)
        vm.joinCircle("VALID6")
        assertEquals(TrackViewModel.MSG_CIRCLE_CODE_INVALID_FORMAT, vm.uiState.value.circleDialogError)

        // Unknown code rejected
        vm.joinCircle("NOPENOPE")
        advanceUntilIdle()
        assertEquals(TrackViewModel.MSG_CIRCLE_CODE_NOT_FOUND, vm.uiState.value.circleDialogError)

        // Expired code rejected
        vm.joinCircle("EXPIRED9")
        advanceUntilIdle()
        assertEquals(TrackViewModel.MSG_CIRCLE_CODE_EXPIRED, vm.uiState.value.circleDialogError)

        // Valid code succeeds, typed in lower case with a separator
        vm.joinCircle("vali-dabc")
        advanceUntilIdle()
        assertEquals("circle-ext", vm.uiState.value.selectedCircleId)

        // Duplicate membership rejected
        vm.joinCircle("VALIDABC")
        advanceUntilIdle()
        assertEquals(TrackViewModel.MSG_CIRCLE_ALREADY_MEMBER, vm.uiState.value.circleDialogError)
    }

    @Test
    fun `opening Circle displays all wearers simultaneously with own faces and live vs offline states`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        val bandRepos = mutableMapOf<String, FakeAlertRepository>()
        val repoA = FakeAlertRepository(latest = alertAt("band-a", t0 - 30_000L, 10.31, 123.88, "CHECKIN", 1))
        val repoB = FakeAlertRepository(latest = alertAt("band-b", t0 - 600_000L, 10.32, 123.89, "TRACKING_UPDATE", 2))
        val repoC = FakeAlertRepository(latest = null) // no location yet
        bandRepos["band-a"] = repoA
        bandRepos["band-b"] = repoB
        bandRepos["band-c"] = repoC

        val family = Circle(id = "c1", name = "Family Circle", ownerUid = "uid-1", memberCount = 3)
        circleRepo.circlesFlow.value = Result.success(listOf(family))
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", "https://example.com/alice.jpg", CircleRole.WEARER, "band-a", isCurrentUser = true),
                CircleMember("uid-2", "Bob", "https://example.com/bob.jpg", CircleRole.GUARDIAN, "band-b"),
                CircleMember("uid-3", "Cara", null, CircleRole.GUARDIAN, "band-c"),
                CircleMember("uid-4", "Dan", null, CircleRole.GUARDIAN, null) // no band paired
            )
        )

        val clock = FakeClock(t0)
        val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val bandStore = FakeBandSelectionStore()
        val vm = TrackViewModel(
            FakeAlertRepository(),
            FakeAuthRepository(signedIn = true, providers = setOf(SignInProvider.GOOGLE), user = User("uid-1", "Alice", "a@g.com")),
            FakeMapLayerPrefs(),
            clock = clock,
            staleTicks = ticks,
            bandSelectionStore = bandStore,
            circleRepository = circleRepo,
            circleSelectionStore = FakeCircleSelectionStore(),
            alertRepositoryForBand = { id -> bandRepos.getValue(id) }
        )
        advanceUntilIdle()

        val members = vm.uiState.value.circleMembers
        assertEquals(4, members.size)

        // All wearers with valid fixes appear simultaneously; missing locations excluded safely
        val located = vm.uiState.value.circleMembersWithLocation
        assertEquals(listOf("uid-1", "uid-2"), located.map { it.uid })

        // Distinct profile pictures per wearer (never watcher's photo for everyone)
        val alice = members.first { it.uid == "uid-1" }
        val bob = members.first { it.uid == "uid-2" }
        val cara = members.first { it.uid == "uid-3" }
        assertEquals("https://example.com/alice.jpg", alice.face.photoUrl)
        assertEquals("https://example.com/bob.jpg", bob.face.photoUrl)
        assertNull(cara.face.photoUrl)
        assertEquals("C", cara.face.initials)

        // Live vs offline staleness
        assertTrue(alice.isOnline)
        assertFalse(bob.isOnline)
        assertEquals(Elapsed.Minutes(10), bob.elapsed)

        // Selecting Bob highlights Bob WITHOUT removing Alice or anyone else
        vm.onCircleMemberSelected("uid-2")
        assertEquals("uid-2", vm.uiState.value.selectedCircleMemberUid)
        assertEquals(4, vm.uiState.value.circleMembers.size)
        assertEquals(2, vm.uiState.value.circleMembersWithLocation.size)
        assertEquals("band-b", bandStore.selected.value)

        // Live update for Bob refreshes Bob's location & flips him online
        repoB.emitLatest(alertAt("band-b", t0, 10.35, 123.91, "PANIC", 3))
        advanceUntilIdle()
        val updatedBob = vm.uiState.value.circleMembers.first { it.uid == "uid-2" }
        assertEquals(10.35, updatedBob.location?.lat)
        assertTrue(updatedBob.isOnline)
        assertTrue(updatedBob.isPanic)

        // Failure on repoB retains Bob's last known location
        repoB.failLatest(AlertError.Network)
        advanceUntilIdle()
        val offlineBob = vm.uiState.value.circleMembers.first { it.uid == "uid-2" }
        assertEquals(10.35, offlineBob.location?.lat)
        assertTrue(offlineBob.hasError)
    }

    @Test
    fun `switching Circles or switching to Personal mode detaches previous Circle listeners`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        val repoA = FakeAlertRepository()
        val repoB = FakeAlertRepository()
        val c1 = Circle(id = "c1", name = "Family", ownerUid = "uid-1", memberCount = 1)
        val c2 = Circle(id = "c2", name = "Work", ownerUid = "uid-1", memberCount = 1)
        circleRepo.circlesFlow.value = Result.success(listOf(c1, c2))
        circleRepo.setMembers("c1", listOf(CircleMember("uid-1", "Alice", null, CircleRole.WEARER, "band-a", isCurrentUser = true)))
        circleRepo.setMembers("c2", listOf(CircleMember("uid-1", "Alice", null, CircleRole.WEARER, "band-b", isCurrentUser = true)))

        val store = FakeCircleSelectionStore()
        val vm = TrackViewModel(
            FakeAlertRepository(),
            FakeAuthRepository(signedIn = true),
            FakeMapLayerPrefs(),
            clock = FakeClock(t0),
            staleTicks = MutableSharedFlow(),
            circleRepository = circleRepo,
            circleSelectionStore = store,
            alertRepositoryForBand = { id -> if (id == "band-a") repoA else repoB }
        )
        advanceUntilIdle()

        assertEquals(1, repoA.activeLatestCollectors)
        assertEquals(0, repoB.activeLatestCollectors)

        // Switch to c2 -> c1 listener detached, c2 attached
        vm.onCircleSelected("c2")
        advanceUntilIdle()
        assertEquals(0, repoA.activeLatestCollectors)
        assertEquals(1, repoB.activeLatestCollectors)

        // Switch to Personal mode -> all Circle listeners detached
        vm.onCircleSelected(null)
        advanceUntilIdle()
        assertEquals(CircleSelectionStore.PERSONAL_MODE_ID, store.selected.value)
        assertFalse(vm.uiState.value.isCircleMode)
        assertEquals(0, repoA.activeLatestCollectors)
        assertEquals(0, repoB.activeLatestCollectors)
    }

    @Test
    fun `removed member loses access to Circle members and locations immediately`() = runTest {
        val circleRepo = FakeCircleRepository("uid-2", "Bob")
        val repoA = FakeAlertRepository(latest = alertAt("band-a", t0, 10.31, 123.88))
        val c1 = Circle(id = "c1", name = "Family", ownerUid = "uid-1", memberCount = 2)
        circleRepo.circlesFlow.value = Result.success(listOf(c1))
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", null, CircleRole.WEARER, "band-a"),
                CircleMember("uid-2", "Bob", null, CircleRole.GUARDIAN, null, isCurrentUser = true)
            )
        )

        val vm = TrackViewModel(
            FakeAlertRepository(),
            FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            FakeMapLayerPrefs(),
            clock = FakeClock(t0),
            staleTicks = MutableSharedFlow(),
            circleRepository = circleRepo,
            circleSelectionStore = FakeCircleSelectionStore(),
            alertRepositoryForBand = { repoA }
        )
        advanceUntilIdle()
        assertEquals(1, repoA.activeLatestCollectors)

        // Admin removes Bob
        circleRepo.failMembers("c1", CircleError.NotMember)
        advanceUntilIdle()

        assertEquals(0, repoA.activeLatestCollectors)
        assertTrue(vm.uiState.value.circleMembers.isEmpty())
        assertEquals(TrackViewModel.MSG_CIRCLE_NOT_MEMBER, vm.uiState.value.circleMembersError)
    }
}
