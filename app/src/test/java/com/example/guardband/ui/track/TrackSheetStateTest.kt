package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.Circle
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.AlertPlaces
import com.example.guardband.ui.device.BandPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Track sheet per view (2026-12-11, feature/track-sheet-views): which
 * layout the sheet shows, when the invite plus shows, and what the profile
 * card's chips and address say. All of it is derived in [TrackUiState], so
 * these are plain state tests.
 */
class TrackSheetStateTest {

    private val ownCircle = Circle(id = "band-me", ownerUid = "uid-me", bandId = "band-me")
    private val guarded = Circle(id = "band-cam", ownerUid = "uid-cam", ownerName = "Camille Reyes", bandId = "band-cam")
    private val own = TrackView.Own("band-me")
    private val guarding = TrackView.Guarding(guarded)

    private val here = Alert.Location(14.5547, 121.0244, 5.0)

    private fun alert(type: AlertType, seq: Long = 1, location: Alert.Location? = here) = Alert(
        schemaVersion = "1.0",
        deviceId = "band-cam",
        type = type.name,
        timestamp = "2026-12-11T08:12:00Z",
        location = location,
        sequenceId = seq
    )

    private fun loaded(view: TrackView?, owned: List<Circle> = listOf(ownCircle)) = TrackUiState(
        isLoading = false,
        views = listOfNotNull(view),
        viewsResolved = true,
        isViewsLoading = false,
        selectedView = view,
        ownedCircles = owned
    )

    // ── Which layout ──────────────────────────────────────────────────────────

    @Test
    fun `own band shows the Circle layout`() {
        val state = loaded(own)
        assertTrue(state.isOwnBand)
        assertFalse(state.showProfileSheet)
    }

    @Test
    fun `a guarded band shows the profile card`() {
        val state = loaded(guarding, owned = emptyList())
        assertFalse(state.isOwnBand)
        assertTrue(state.showProfileSheet)
    }

    @Test
    fun `no view keeps the Circle layout and no profile card`() {
        val state = loaded(null, owned = emptyList())
        assertFalse(state.isOwnBand)
        assertFalse(state.showProfileSheet)
    }

    // ── The plus ──────────────────────────────────────────────────────────────

    @Test
    fun `plus shows for a wearer on its own band with its Circle`() {
        assertTrue(loaded(own).showInviteButton)
    }

    @Test
    fun `plus is hidden on someone else's band, even for a wearer`() {
        // A wearer who also guards Camille, looking at Camille's band.
        assertFalse(loaded(guarding, owned = listOf(ownCircle)).showInviteButton)
    }

    @Test
    fun `plus is hidden for a guardian with no band of its own`() {
        assertFalse(loaded(guarding, owned = emptyList()).showInviteButton)
        assertFalse(loaded(null, owned = emptyList()).showInviteButton)
    }

    @Test
    fun `plus is hidden on the own band until its Circle exists`() {
        assertFalse(loaded(own, owned = emptyList()).showInviteButton)
    }

    @Test
    fun `plus is hidden while the views are loading`() {
        assertFalse(loaded(own).copy(isViewsLoading = true).showInviteButton)
        assertFalse(TrackUiState(isViewsLoading = true).showInviteButton)
    }

    // ── The status chip ───────────────────────────────────────────────────────

    @Test
    fun `status chip says Reporting while the band reports`() {
        val state = loaded(guarding).copy(hasReported = true, isOnline = true, elapsed = Elapsed.Seconds(20))
        assertSame(ProfileStatus.Reporting, state.profileStatus)
    }

    @Test
    fun `status chip says Last seen once the band is quiet`() {
        val state = loaded(guarding).copy(hasReported = true, isOnline = false, elapsed = Elapsed.Minutes(30))
        assertEquals(ProfileStatus.LastSeen(Elapsed.Minutes(30)), state.profileStatus)
    }

    @Test
    fun `status chip says time unknown when the report time cannot be read`() {
        val state = loaded(guarding).copy(hasReported = true, isOnline = false, elapsed = null)
        assertSame(ProfileStatus.LastSeenUnknown, state.profileStatus)
    }

    @Test
    fun `status chip is hidden for a band that never reported, and while loading`() {
        assertSame(ProfileStatus.Hidden, loaded(guarding).copy(hasReported = false).profileStatus)
        assertSame(
            ProfileStatus.Hidden,
            loaded(guarding).copy(isLoading = true, hasReported = true, isOnline = true).profileStatus
        )
    }

    // ── The battery and check-in chips ────────────────────────────────────────

    @Test
    fun `battery chip is low at the low-battery level and below`() {
        val at = AlertFormatting.LOW_BATTERY_PERCENT
        assertTrue(loaded(guarding).copy(battery = Alert.Battery(at, false)).profileBatteryLow)
        assertTrue(loaded(guarding).copy(battery = Alert.Battery(at - 1, false)).profileBatteryLow)
        assertFalse(loaded(guarding).copy(battery = Alert.Battery(at + 1, false)).profileBatteryLow)
        assertFalse(loaded(guarding).copy(battery = null).profileBatteryLow)
    }

    @Test
    fun `check-in chip is hidden when the band never checked in`() {
        assertNull(loaded(guarding).profileCheckIn)
        val checkIn = alert(AlertType.CHECKIN)
        val state = loaded(guarding).copy(lastCheckIn = TrackSignal.Latest(checkIn, Elapsed.Minutes(4)))
        assertEquals(checkIn, state.profileCheckIn)
    }

    // ── The address ───────────────────────────────────────────────────────────

    @Test
    fun `an alert's position reads by the name the alert screens found`() {
        val state = loaded(guarding).copy(
            located = alert(AlertType.CHECKIN),
            placeNames = mapOf(AlertPlaces.keyOf(here) to "Ayala Ave, Makati")
        )
        assertEquals(BandPosition.Named("Ayala Ave, Makati"), state.profilePlace)
    }

    @Test
    fun `an alert's position with no name found yet reads unnamed`() {
        val state = loaded(guarding).copy(located = alert(AlertType.PANIC))
        assertSame(BandPosition.Unnamed, state.profilePlace)
    }

    @Test
    fun `a tracking position is never named, even if a name is known for its point`() {
        val state = loaded(guarding).copy(
            located = alert(AlertType.TRACKING_UPDATE),
            placeNames = mapOf(AlertPlaces.keyOf(here) to "Ayala Ave, Makati")
        )
        assertSame(BandPosition.Moving, state.profilePlace)
    }

    @Test
    fun `no position reads as none`() {
        assertSame(BandPosition.None, loaded(guarding).profilePlace)
    }

    // ── See members ───────────────────────────────────────────────────────────

    @Test
    fun `members strip shows on the profile card only after See members`() {
        assertFalse(loaded(guarding).showProfileMembers)
        assertTrue(loaded(guarding).copy(profileMembersShown = true).showProfileMembers)
        // The flag means nothing on the own band, whose layout always lists them.
        assertFalse(loaded(own).copy(profileMembersShown = true).showProfileMembers)
    }

    // ── The panic look (Stitch home_track_watcher_alert, 2026-12-12) ─────────

    @Test
    fun `an unanswered panic turns the chrome red and the profile card to its panic form`() {
        val state = loaded(guarding, owned = emptyList()).copy(bandPanic = alert(AlertType.PANIC, seq = 9))
        assertTrue(state.panicChrome)
        assertTrue(state.showProfilePanic)
    }

    @Test
    fun `an acknowledged panic is not red any more`() {
        val state = loaded(guarding, owned = emptyList()).copy(
            bandPanic = alert(AlertType.PANIC, seq = 9),
            panicAcks = mapOf(9L to mapOf("uid-ana" to 1L))
        )
        assertFalse(state.panicChrome)
        assertFalse(state.showProfilePanic)
    }

    @Test
    fun `a panic on the own band is red but has no profile card`() {
        val state = loaded(own).copy(bandPanic = alert(AlertType.PANIC, seq = 9))
        assertTrue(state.panicChrome)
        assertFalse(state.showProfilePanic)
    }

    @Test
    fun `no panic, no red`() {
        val state = loaded(guarding, owned = emptyList())
        assertFalse(state.panicChrome)
        assertFalse(state.showProfilePanic)
    }
}
