package com.example.guardband.ui.contacts

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.PlaceLookup
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakePlaceRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.avatar.AvatarPhoto
import com.example.guardband.ui.device.BandPosition
import com.example.guardband.ui.track.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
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
 * The Circle half of the Safety tab (2026-12-10): the wearer's guardians
 * with their Primary switch, Remove, the invite on a tap, and "Add from your
 * Circle".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SafetyCircleViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val me = FakeAuthRepository.DEFAULT_USER.id
    private val circles = FakeCircleRepository(currentUid = me)
    private val now = 1_000_000L

    private val own = Circle(id = "bandW", ownerUid = me, ownerName = "Wena Wearer", memberCount = 3, bandId = "bandW")
    private val guarded = Circle(id = "bandX", ownerUid = "uid-x", ownerName = "Xia", memberCount = 2, bandId = "bandX")

    private fun guardian(uid: String, name: String, primary: Boolean = false) =
        CircleMember(uid = uid, displayName = name, role = CircleRole.GUARDIAN, isPrimary = primary)

    private val wearerMember = CircleMember(uid = me, displayName = "Wena Wearer", role = CircleRole.WEARER, isCurrentUser = true)

    private class Opened(val vm: SafetyCircleViewModel, val events: List<SafetyCircleEvent>) {
        val state get() = vm.uiState.value
        fun messages() = events.filterIsInstance<SafetyCircleEvent.ShowMessage>().map { it.text }
    }

    private fun TestScope.open(): Opened {
        val vm = SafetyCircleViewModel(circles, FakeAuthRepository(signedIn = true), Clock { now }, emptyFlow())
        val seen = mutableListOf<SafetyCircleEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        advanceUntilIdle()
        return Opened(vm, seen)
    }

    /** [open] with the guarded bands readable: [bands] by band id. */
    private fun TestScope.openWithBands(
        bands: Map<String, FakeAlertRepository>,
        places: FakePlaceRepository = FakePlaceRepository()
    ): Opened {
        val vm = SafetyCircleViewModel(
            circles, FakeAuthRepository(signedIn = true), Clock { now }, emptyFlow(),
            alertsFor = { band -> bands.getValue(band) },
            placeRepository = places
        )
        val seen = mutableListOf<SafetyCircleEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        advanceUntilIdle()
        return Opened(vm, seen)
    }

    /** A report from bandX at [atIso], at Cebu City unless [location] says otherwise. */
    private fun report(
        type: AlertType = AlertType.CHECKIN,
        atIso: String = NOW_ISO,
        location: Alert.Location? = Alert.Location(10.3157, 123.8854),
        percent: Int = 84
    ) = Alert(
        schemaVersion = "1.0", deviceId = "bandX", type = type.name, timestamp = atIso,
        location = location, battery = Alert.Battery(percent, false), sequenceId = 7
    )

    private fun seed(vararg members: CircleMember, circle: Circle = own) {
        circles.circlesFlow.value = Result.success(listOf(circle.copy(primaryUids = members.filter { it.isPrimary }.map { it.uid }), guarded))
        circles.setMembers(circle.id, listOf(wearerMember) + members)
    }

    @Test
    fun `a wearer sees its Circle's guardians, never itself, and the Circles it guards`() = runTest {
        seed(guardian("g1", "Ana"), guardian("g2", "Ben", primary = true))
        val s = open().state

        assertEquals("bandW", s.ownCircle?.id)
        assertEquals(listOf("g1", "g2"), s.watchers.map { it.uid })
        assertEquals(listOf(false, true), s.watchers.map { it.isPrimary })
        assertEquals(listOf("bandX"), s.guarded.map { it.id })
        assertTrue(s.showWatchers)
    }

    @Test
    fun `the Circles list starts with the wearer's own row, never a guardian and never primary`() = runTest {
        seed(guardian("g1", "Ana"), guardian("g2", "Ben", primary = true))
        val s = open().state

        val wearer = s.wearer!!
        assertEquals(me, wearer.uid)
        assertTrue(wearer.isWearer)
        assertFalse(wearer.isPrimary)
        assertFalse(wearer.primaryEnabled)
        assertEquals(listOf(me, "g1", "g2"), s.memberRows.map { it.uid })
        // The wearer's row counts for nothing the guardians decide.
        assertEquals(1, s.primaryCount)
        assertEquals(listOf("g1", "g2"), s.watchers.map { it.uid })
    }

    @Test
    fun `losing the own Circle drops the wearer's row too`() = runTest {
        seed(guardian("g1", "Ana"))
        val o = open()
        circles.circlesFlow.value = Result.success(listOf(guarded))
        advanceUntilIdle()
        assertNull(o.state.wearer)
        assertTrue(o.state.memberRows.isEmpty())
    }

    // ── The Watching cards' photos and bands (2026-12-12) ───────────────────

    @Test
    fun `a Watching card shows the wearer's photo once that Circle's members are read`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val photo = "https://example.com/xia.jpg"
        circles.setMembers(
            guarded.id,
            listOf(CircleMember(uid = "uid-x", displayName = "Xia Cruz", role = CircleRole.WEARER, photoUrl = photo))
        )
        val row = open().state.guardedRows.single()

        assertEquals(AvatarPhoto.vettedUrl(photo), row.face?.photoUrl)
        assertEquals("XC", row.face?.initials)
    }

    @Test
    fun `the guarded bands are read only while Watching shows`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val band = FakeAlertRepository(latest = report())
        val o = openWithBands(mapOf("bandX" to band))

        assertEquals(0, band.activeLatestCollectors)
        assertNull(o.state.guardedRows.single().band)

        o.vm.setWatchingVisible(true)
        advanceUntilIdle()
        assertEquals(1, band.activeLatestCollectors)
        assertTrue(o.state.guardedRows.single().band!!.hasReported)

        o.vm.setWatchingVisible(false)
        advanceUntilIdle()
        assertEquals(0, band.activeLatestCollectors)
        // Hidden, the card keeps what it last showed.
        assertTrue(o.state.guardedRows.single().band!!.hasReported)
    }

    @Test
    fun `an alert's position is named by its city, with the battery and a Reporting dot`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val places = FakePlaceRepository()
        val o = openWithBands(mapOf("bandX" to FakeAlertRepository(latest = report())), places)
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()

        val band = o.state.guardedRows.single().band!!
        assertEquals(BandPosition.Named("Cebu City"), band.position)
        assertEquals(84, band.battery?.percent)
        assertTrue(band.isReporting)
        assertEquals(1, places.asked.size)
    }

    @Test
    fun `a tracking position reads On the move and is never sent to the geocoder`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val places = FakePlaceRepository()
        val o = openWithBands(
            mapOf("bandX" to FakeAlertRepository(latest = report(type = AlertType.TRACKING_UPDATE))), places
        )
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()

        assertEquals(BandPosition.Moving, o.state.guardedRows.single().band!!.position)
        assertTrue(places.asked.isEmpty())
    }

    @Test
    fun `a band quiet for more than three minutes is not reporting`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val o = openWithBands(mapOf("bandX" to FakeAlertRepository(latest = report(atIso = "1970-01-01T00:00:00Z"))))
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()

        val band = o.state.guardedRows.single().band!!
        assertTrue(band.hasReported)
        assertFalse(band.isReporting)
    }

    @Test
    fun `an unnamed place stays unnamed when the geocoder has nothing`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val places = FakePlaceRepository { _, _ -> PlaceLookup.NotFound }
        val o = openWithBands(mapOf("bandX" to FakeAlertRepository(latest = report())), places)
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()

        assertEquals(BandPosition.Unnamed, o.state.guardedRows.single().band!!.position)
    }

    @Test
    fun `losing access to a band clears its card, another failure keeps it`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val bandX = FakeAlertRepository(latest = report())
        val o = openWithBands(mapOf("bandX" to bandX))
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()

        bandX.failLatest(AlertError.Network)
        advanceUntilIdle()
        assertTrue(o.state.guardedRows.single().band!!.hasReported)

        bandX.failLatest(AlertError.PermissionDenied)
        advanceUntilIdle()
        assertNull(o.state.guardedRows.single().band)
    }

    @Test
    fun `a Circle left takes its band listener with it`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val bandX = FakeAlertRepository(latest = report())
        val o = openWithBands(mapOf("bandX" to bandX))
        o.vm.setWatchingVisible(true)
        advanceUntilIdle()
        assertEquals(1, bandX.activeLatestCollectors)

        circles.circlesFlow.value = Result.success(emptyList())
        advanceUntilIdle()
        assertEquals(0, bandX.activeLatestCollectors)
        assertTrue(o.state.guardedRows.isEmpty())
    }

    @Test
    fun `an account with no Circle of its own shows no watchers`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val s = open().state
        assertNull(s.ownCircle)
        assertFalse(s.showWatchers)
        assertEquals(listOf("bandX"), s.guarded.map { it.id })
    }

    @Test
    fun `the Primary switch makes a guardian primary, and clears it`() = runTest {
        seed(guardian("g1", "Ana"))
        val o = open()
        o.vm.onPrimaryToggled("g1", true)
        advanceUntilIdle()
        assertEquals(listOf(Triple("bandW", "g1", true)), circles.primaryCalls)
        assertTrue(o.state.watchers.single().isPrimary)

        o.vm.onPrimaryToggled("g1", false)
        advanceUntilIdle()
        assertFalse(o.state.watchers.single().isPrimary)
    }

    @Test
    fun `at three primary the others' switches are off, and a fourth is refused with the reason`() = runTest {
        seed(
            guardian("g1", "Ana", primary = true),
            guardian("g2", "Ben", primary = true),
            guardian("g3", "Cy", primary = true),
            guardian("g4", "Dee")
        )
        val o = open()
        assertTrue(o.state.primaryFull)
        assertEquals(listOf(true, true, true, false), o.state.watchers.map { it.primaryEnabled })

        o.vm.onPrimaryToggled("g4", true)
        advanceUntilIdle()
        assertTrue(circles.primaryCalls.isEmpty())
        assertEquals(listOf(SafetyCircleViewModel.MSG_PRIMARY_FULL), o.messages())
    }

    @Test
    fun `the repository's own refusal of a fourth is worded the same`() = runTest {
        seed(guardian("g1", "Ana"))
        circles.setPrimaryResult = Result.failure(CircleError.PrimaryFull)
        val o = open()
        o.vm.onPrimaryToggled("g1", true)
        advanceUntilIdle()
        assertEquals(listOf(SafetyCircleViewModel.MSG_PRIMARY_FULL), o.messages())
    }

    @Test
    fun `a guardian dropping its own slot shows on the wearer's tab`() = runTest {
        seed(guardian("g1", "Ana", primary = true))
        val o = open()
        assertTrue(o.state.watchers.single().isPrimary)

        // The guardian steps down on its own phone: the record changes.
        circles.setMembers("bandW", listOf(wearerMember, guardian("g1", "Ana", primary = false)))
        advanceUntilIdle()
        assertFalse(o.state.watchers.single().isPrimary)
    }

    @Test
    fun `Remove takes the guardian out`() = runTest {
        seed(guardian("g1", "Ana"), guardian("g2", "Ben"))
        val o = open()
        o.vm.onRemoveWatcherConfirmed("g1")
        advanceUntilIdle()
        assertEquals(listOf("g2"), o.state.watchers.map { it.uid })
        assertEquals(listOf(SafetyCircleViewModel.MSG_MEMBER_REMOVED), o.messages())
    }

    @Test
    fun `no code is made until Create invite is tapped`() = runTest {
        seed()
        val o = open()
        assertEquals(InviteState.None, o.state.invite)
        assertEquals(0, circles.regenerateCalls)

        o.vm.onCreateInviteClicked()
        advanceUntilIdle()
        assertEquals(1, circles.regenerateCalls)
        assertTrue(o.state.invite is InviteState.Live)
        assertTrue(o.messages().isEmpty())
    }

    @Test
    fun `a live code is shared with its link and copied as shown, and can be cancelled`() = runTest {
        seed(circle = own.copy(inviteCode = "ABCD2345", inviteExpiresAt = now + 3_600_000L))
        val o = open()
        o.vm.onShareInviteClicked()
        o.vm.onCopyInviteClicked()
        val share = o.events.filterIsInstance<SafetyCircleEvent.ShareInvite>().single()
        assertTrue(share.text.contains("ABCD-2345"))
        assertEquals(SafetyCircleEvent.CopyInvite("ABCD-2345"), o.events.filterIsInstance<SafetyCircleEvent.CopyInvite>().single())

        o.vm.onRevokeInviteClicked()
        advanceUntilIdle()
        assertEquals(InviteState.None, o.state.invite)
        assertEquals(listOf(SafetyCircleViewModel.MSG_CODE_REVOKED), o.messages())
    }

    @Test
    fun `an expired code is not shared, and Regenerate makes a new one`() = runTest {
        seed(circle = own.copy(inviteCode = "ABCD2345", inviteExpiresAt = now - 1))
        val o = open()
        assertEquals(InviteState.Expired("ABCD2345"), o.state.invite)
        o.vm.onShareInviteClicked()
        assertTrue(o.events.none { it is SafetyCircleEvent.ShareInvite })

        o.vm.onRegenerateInviteClicked()
        advanceUntilIdle()
        assertEquals(1, circles.regenerateCalls)
        assertEquals(listOf(SafetyCircleViewModel.MSG_CODE_REGENERATED), o.messages())
    }

    @Test
    fun `Add from your Circle offers the guardians who shared a number, by name`() = runTest {
        seed(guardian("g1", "Ben"), guardian("g2", "Ana"), guardian("g3", "Cy"))
        circles.phonesByCircle["bandW"] = mapOf("g1" to "+639171234561", "g2" to "+639171234562", "gone" to "+639171234569")
        val o = open()
        o.vm.onAddFromCircleClicked()
        advanceUntilIdle()

        val pick = o.events.filterIsInstance<SafetyCircleEvent.PickFromCircle>().single()
        assertEquals(
            listOf(Triple("g2", "Ana", "+639171234562"), Triple("g1", "Ben", "+639171234561")),
            pick.candidates.map { Triple(it.uid, it.name, it.phone) }
        )
        // Each carries the member row's face, for the picker's photo or initials.
        val ana = o.vm.uiState.value.watchers.single { it.uid == "g2" }
        assertEquals(ana.face, pick.candidates.first().face)
    }

    @Test
    fun `with no shared numbers Add from your Circle says so`() = runTest {
        seed(guardian("g1", "Ana"))
        val o = open()
        o.vm.onAddFromCircleClicked()
        advanceUntilIdle()
        assertEquals(listOf(SafetyCircleViewModel.MSG_NO_SHARED_NUMBERS), o.messages())
    }

    // ── Guardian view (B6) ────────────────────────────────────────────────────

    @Test
    fun `a guardian with no band sees each Circle it guards by the wearer's first name`() = runTest {
        val other = Circle(id = "bandY", ownerUid = "uid-y", ownerName = "Yuri Santos", memberCount = 2, bandId = "bandY")
        circles.circlesFlow.value = Result.success(listOf(guarded.copy(ownerName = "Xia Cruz", primaryUids = listOf(me)), other))
        val s = open().state

        assertNull(s.ownCircle)
        assertTrue(s.showGuarding)
        assertEquals(
            listOf(Triple("bandX", "Xia", true), Triple("bandY", "Yuri", false)),
            s.guardedRows.map { Triple(it.circleId, it.wearerLabel, it.isPrimary) }
        )
    }

    @Test
    fun `a Watching card carries the wearer's initials and the Circle's band, for View Map`() = runTest {
        val other = Circle(id = "bandY", ownerUid = "uid-y", ownerName = "Yuri Santos", memberCount = 2, bandId = "bandY")
        circles.circlesFlow.value = Result.success(listOf(guarded.copy(ownerName = "Xia Cruz"), other))
        val rows = open().state.guardedRows

        assertEquals(listOf("XC", "YS"), rows.map { it.face?.initials })
        assertEquals(listOf<String?>(null, null), rows.map { it.face?.photoUrl })
        assertEquals(listOf("bandX", "bandY"), rows.map { it.bandId })
    }

    @Test
    fun `People you look out for is hidden when the account guards no other Circle`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(own))
        circles.setMembers(own.id, listOf(wearerMember))
        val s = open().state
        assertFalse(s.showGuarding)
        assertTrue(s.guardedRows.isEmpty())
    }

    @Test
    fun `Leave takes the Circle off the list`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val o = open()
        o.vm.onLeaveConfirmed("bandX")
        advanceUntilIdle()
        assertTrue(o.state.guardedRows.isEmpty())
        assertEquals(listOf(SafetyCircleViewModel.MSG_LEFT_CIRCLE), o.messages())
    }

    @Test
    fun `a primary guardian can step down, and the row says so at once`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded.copy(primaryUids = listOf(me))))
        val o = open()
        o.vm.onStepDownClicked("bandX")
        advanceUntilIdle()
        assertEquals(listOf("bandX"), circles.stepDownCalls)
        assertFalse(o.state.guardedRows.single().isPrimary)
        assertEquals(listOf(SafetyCircleViewModel.MSG_STEPPED_DOWN), o.messages())
    }

    @Test
    fun `step down does nothing for a guardian who is not primary`() = runTest {
        circles.circlesFlow.value = Result.success(listOf(guarded))
        val o = open()
        o.vm.onStepDownClicked("bandX")
        advanceUntilIdle()
        assertTrue(circles.stepDownCalls.isEmpty())
        assertTrue(o.messages().isEmpty())
    }

    private companion object {
        /** The test clock's `now` (1 000 000 ms) as a band timestamp. */
        const val NOW_ISO = "1970-01-01T00:16:40Z"
    }
}
