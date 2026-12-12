package com.example.guardband.ui.device

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import com.example.guardband.data.repository.AuthError
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeDisplayNameRepository
import com.example.guardband.testing.FakePhoneRepository
import com.example.guardband.testing.FakeBandRepository.Companion.watcher
import com.example.guardband.testing.FakeBandRepository.Companion.wearer
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.alert.AlertPlaces
import com.example.guardband.ui.alert.AlertUiState
import com.example.guardband.ui.avatar.AvatarPhoto
import com.example.guardband.ui.contacts.ContactsUiState
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.Elapsed
import com.example.guardband.data.repository.DisplayNameError
import com.example.guardband.data.repository.PhoneError
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * The Device tab's state: the header and connected account from the session,
 * the band card from the alert screens' state (paired with data, paired with
 * none), the account's own number from the Safety tab's, and the display
 * name (2026-12-12).
 *
 * Every ViewModel is built inside its test, never in a field, because it
 * launches the profile read in `init` (handoff §9).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val profiles = FakeUserProfileRepository()

    private val bands = FakeBandRepository()

    private val selection = FakeBandSelectionStore()

    private val phones = FakePhoneRepository()

    private val displayNames = FakeDisplayNameRepository()

    /**
     * Built, then run up to idle, so the band list (and the profile read)
     * have landed as they would before the first frame on a phone.
     */
    private fun viewModel(
        providers: Set<SignInProvider> = setOf(SignInProvider.PASSWORD),
        emailVerified: Boolean = true,
        user: User = FakeAuthRepository.DEFAULT_USER,
        signedIn: Boolean = true
    ) = DeviceViewModel(
        FakeAuthRepository(
            signedIn = signedIn,
            providers = providers,
            emailVerified = emailVerified,
            user = user
        ),
        profiles,
        bands,
        selection,
        phones,
        displayNames
    ).also { settle() }

    private fun settle() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    private val DeviceViewModel.band: BandCard
        get() = (uiState.value.pairing as DevicePairing.Paired).band

    /** 2026-10-27T12:00:00Z, the alert screens' "now". */
    private val now = BandStatus.parseIsoUtcMillis("2026-10-27T12:00:00Z")!!

    private fun loaded(
        newestReport: Alert?,
        latest: Alert? = null,
        placeNames: Map<String, String> = emptyMap(),
        nowMillis: Long = now
    ) = AlertUiState(
        isLoading = false,
        latest = latest,
        history = listOfNotNull(latest),
        newestReport = newestReport,
        placeNames = placeNames,
        nowMillis = nowMillis
    )

    // ── Pairing ───────────────────────────────────────────────────────────────

    @Test
    fun `the band the account wears is paired, with its id`() {
        val vm = viewModel()

        val pairing = vm.uiState.value.pairing
        assertTrue(pairing is DevicePairing.Paired)
        assertEquals(BAND_ID, (pairing as DevicePairing.Paired).bandId)
    }

    @Test
    fun `before the bands are read the tab is loading, not unpaired`() {
        val vm = DeviceViewModel(FakeAuthRepository(), profiles, bands)

        assertEquals(DevicePairing.Loading, vm.uiState.value.pairing)
    }

    @Test
    fun `an account with no band is unpaired`() {
        bands.bands.value = emptyList()

        assertEquals(DevicePairing.Unpaired, viewModel().uiState.value.pairing)
    }

    @Test
    fun `watching a friend's band is not wearing one`() {
        bands.bands.value = listOf(watcher("friend-band"))

        assertEquals(DevicePairing.Unpaired, viewModel().uiState.value.pairing)
    }

    @Test
    fun `the own band is shown even when watched bands come first`() {
        bands.bands.value = listOf(watcher("friend-band"), wearer("my-band"))

        val pairing = viewModel().uiState.value.pairing as DevicePairing.Paired

        assertEquals("my-band", pairing.bandId)
    }

    @Test
    fun `alerts arriving while unpaired change nothing`() {
        bands.bands.value = listOf(watcher("friend-band"))
        val vm = viewModel()

        vm.onAlertsChanged(loaded(newestReport = alert(5, "PANIC", timestamp = "2026-10-27T11:58:00Z")))

        assertEquals(DevicePairing.Unpaired, vm.uiState.value.pairing)
    }

    @Test
    fun `pairing a band mid-session shows what the alert screens already have`() {
        bands.bands.value = emptyList()
        val vm = viewModel()
        val checkIn = alert(3, "CHECKIN", timestamp = "2026-10-27T11:59:00Z")
        vm.onAlertsChanged(loaded(newestReport = checkIn, latest = checkIn))

        bands.bands.value = listOf(wearer("new-band"))
        settle()

        val pairing = vm.uiState.value.pairing as DevicePairing.Paired
        assertEquals("new-band", pairing.bandId)
        assertTrue(pairing.band.hasReported)
        assertEquals(3L, pairing.band.lastAlert?.alert?.sequenceId)
    }

    @Test
    fun `a different band starts from its own reports, not the old one's`() {
        val vm = viewModel()
        val panic = alert(5, "PANIC", timestamp = "2026-10-27T11:58:00Z")
        vm.onAlertsChanged(loaded(newestReport = panic, latest = panic))
        assertEquals(64, vm.band.battery?.percent)

        // The alert screens are still loading the new band when it arrives.
        vm.onAlertsChanged(AlertUiState(isLoading = true, nowMillis = now))
        bands.bands.value = listOf(wearer("other-band"))
        settle()

        assertEquals("other-band", (vm.uiState.value.pairing as DevicePairing.Paired).bandId)
        assertFalse(vm.band.hasReported)
        assertNull(vm.band.battery)
    }

    @Test
    fun `while Track shows a guarded band the card keeps the own band's last report`() {
        bands.bands.value = listOf(wearer("my-band"), watcher("ana-band"))
        val vm = viewModel()
        val mine = alert(3, "CHECKIN", timestamp = "2026-10-27T11:59:00Z")
        vm.onAlertsChanged(loaded(newestReport = mine, latest = mine))

        selection.select("ana-band")
        val anas = alert(9, "PANIC", timestamp = "2026-10-27T11:59:30Z").copy(battery = Alert.Battery(5, false))
        vm.onAlertsChanged(loaded(newestReport = anas, latest = anas))

        assertEquals(3L, vm.band.lastAlert?.alert?.sequenceId)
        assertEquals(64, vm.band.battery?.percent)
    }

    @Test
    fun `picking the own band again, or a band no longer offered, counts the alerts again`() {
        bands.bands.value = listOf(wearer("my-band"), watcher("ana-band"))
        val vm = viewModel()
        val mine = alert(3, "CHECKIN", timestamp = "2026-10-27T11:59:00Z")

        selection.select("my-band")
        vm.onAlertsChanged(loaded(newestReport = mine, latest = mine))
        assertEquals(3L, vm.band.lastAlert?.alert?.sequenceId)

        selection.select("gone-band")
        val later = alert(4, "CHECKIN", timestamp = "2026-10-27T11:59:30Z")
        vm.onAlertsChanged(loaded(newestReport = later, latest = later))
        assertEquals(4L, vm.band.lastAlert?.alert?.sequenceId)
    }

    // ── Paired, no data ───────────────────────────────────────────────────────

    @Test
    fun `before the first read the band card is loading, not empty`() {
        val vm = viewModel()

        assertTrue(vm.band.isLoading)
        assertFalse(vm.band.showsNoData)
    }

    @Test
    fun `a band that never reported shows the no-data state`() {
        val vm = viewModel()

        vm.onAlertsChanged(loaded(newestReport = null))

        val band = vm.band
        assertFalse(band.isLoading)
        assertFalse(band.hasReported)
        assertTrue(band.showsNoData)
        assertFalse(band.isReporting)
        assertNull(band.lastSeen)
        assertNull(band.battery)
        assertNull(band.lastAlert)
        assertEquals(BandPosition.None, band.position)
    }

    @Test
    fun `a failed first read says so instead of the empty state`() {
        val vm = viewModel()

        vm.onAlertsChanged(AlertUiState(isLoading = false, errorMessage = "failed"))

        assertEquals(DeviceViewModel.MSG_BAND_UNAVAILABLE, vm.band.errorMessage)
        assertFalse(vm.band.showsNoData)
    }

    // ── Paired, with data ─────────────────────────────────────────────────────

    @Test
    fun `a recent report reads as reporting, with its battery and the last alert`() {
        val vm = viewModel()
        val panic = alert(5, "PANIC", timestamp = "2026-10-27T11:58:00Z")
        val key = AlertPlaces.keyOf(panic.location!!)

        vm.onAlertsChanged(
            loaded(newestReport = panic, latest = panic, placeNames = mapOf(key to "Osmeña Blvd, Cebu City"))
        )

        val band = vm.band
        assertTrue(band.hasReported)
        assertTrue(band.isReporting)
        assertEquals(Elapsed.Minutes(2), band.lastSeen)
        assertEquals(64, band.battery?.percent)
        assertFalse(band.isBatteryLow)
        assertEquals(5L, band.lastAlert?.alert?.sequenceId)
        assertEquals(Elapsed.Minutes(2), band.lastAlert?.elapsed)
        assertEquals("Osmeña Blvd, Cebu City", band.lastAlert?.placeName)
        assertEquals(BandPosition.Named("Osmeña Blvd, Cebu City"), band.position)
    }

    @Test
    fun `an older report reads as last seen, and ages on the alert screens' tick`() {
        val vm = viewModel()
        val checkIn = alert(3, "CHECKIN", timestamp = "2026-10-27T11:55:00Z")

        vm.onAlertsChanged(loaded(newestReport = checkIn, latest = checkIn))
        assertFalse(vm.band.isReporting)
        assertEquals(Elapsed.Minutes(5), vm.band.lastSeen)

        vm.onAlertsChanged(loaded(newestReport = checkIn, latest = checkIn, nowMillis = now + 30 * 60_000L))
        assertEquals(Elapsed.Minutes(35), vm.band.lastSeen)
    }

    @Test
    fun `a low battery reading is flagged`() {
        val vm = viewModel()
        val low = alert(4, "LOW_BATTERY", timestamp = "2026-10-27T11:59:00Z")
            .copy(battery = Alert.Battery(percent = 20, isCharging = false))

        vm.onAlertsChanged(loaded(newestReport = low, latest = low))

        assertEquals(20, vm.band.battery?.percent)
        assertTrue(vm.band.isBatteryLow)
    }

    @Test
    fun `a newer tracking update moves the position off the named alert`() {
        val vm = viewModel()
        val panic = alert(5, "PANIC", timestamp = "2026-10-27T11:58:00Z")
        val tracking = alert(6, "TRACKING_UPDATE", timestamp = "2026-10-27T11:59:00Z")
            .copy(location = Alert.Location(10.3300, 123.9000, 6.0))
        val names = mapOf(AlertPlaces.keyOf(panic.location!!) to "Osmeña Blvd, Cebu City")

        vm.onAlertsChanged(loaded(newestReport = tracking, latest = panic, placeNames = names))

        // The tracking point is never named; the last alert keeps its own name.
        assertEquals(BandPosition.Moving, vm.band.position)
        assertEquals(5L, vm.band.lastAlert?.alert?.sequenceId)
        assertEquals("Osmeña Blvd, Cebu City", vm.band.lastAlert?.placeName)
        assertEquals(Elapsed.Minutes(1), vm.band.lastSeen)
    }

    @Test
    fun `an alert position with no name yet reads as unnamed, never as coordinates`() {
        val vm = viewModel()
        val checkIn = alert(3, "CHECKIN", timestamp = "2026-10-27T11:59:00Z")

        vm.onAlertsChanged(loaded(newestReport = checkIn, latest = checkIn))

        assertEquals(BandPosition.Unnamed, vm.band.position)
        assertNull(vm.band.lastAlert?.placeName)
    }

    @Test
    fun `a report without a fix keeps the last known position`() {
        val vm = viewModel()
        val panic = alert(5, "PANIC", timestamp = "2026-10-27T11:58:00Z")
        val noFix = alert(6, "TRACKING_UPDATE", timestamp = "2026-10-27T11:59:00Z")
            .copy(location = null, battery = null)
        val names = mapOf(AlertPlaces.keyOf(panic.location!!) to "Osmeña Blvd, Cebu City")

        vm.onAlertsChanged(loaded(newestReport = panic, latest = panic, placeNames = names))
        vm.onAlertsChanged(loaded(newestReport = noFix, latest = panic, placeNames = names))

        assertEquals(BandPosition.Named("Osmeña Blvd, Cebu City"), vm.band.position)
        assertEquals(64, vm.band.battery?.percent)
    }

    @Test
    fun `a retry in flight keeps what the card already shows`() {
        val vm = viewModel()
        val checkIn = alert(3, "CHECKIN", timestamp = "2026-10-27T11:59:00Z")
        vm.onAlertsChanged(loaded(newestReport = checkIn, latest = checkIn))

        vm.onAlertsChanged(AlertUiState(isLoading = true, latest = checkIn, newestReport = checkIn, nowMillis = now))

        assertFalse(vm.band.isLoading)
        assertTrue(vm.band.hasReported)
        assertEquals(64, vm.band.battery?.percent)
    }

    @Test
    fun `a failure after the band has reported keeps the card and shows no error`() {
        val vm = viewModel()
        val tracking = alert(6, "TRACKING_UPDATE", timestamp = "2026-10-27T11:59:00Z")
        vm.onAlertsChanged(loaded(newestReport = tracking))

        // The alert screens raise their error with only tracking updates on hand.
        vm.onAlertsChanged(
            AlertUiState(isLoading = false, newestReport = tracking, errorMessage = "failed", nowMillis = now)
        )

        assertNull(vm.band.errorMessage)
        assertTrue(vm.band.hasReported)
    }

    // ── Sign-in method and verification ───────────────────────────────────────

    @Test
    fun `a verified email account shows email and verified`() {
        val account = viewModel(providers = setOf(SignInProvider.PASSWORD), emailVerified = true)
            .uiState.value.account

        assertEquals(SignInMethod.EMAIL, account.signInMethod)
        assertTrue(account.emailVerified)
    }

    @Test
    fun `an unverified email account shows not verified`() {
        val account = viewModel(providers = setOf(SignInProvider.PASSWORD), emailVerified = false)
            .uiState.value.account

        assertEquals(SignInMethod.EMAIL, account.signInMethod)
        assertFalse(account.emailVerified)
    }

    @Test
    fun `a Google account is always verified`() {
        val account = viewModel(providers = setOf(SignInProvider.GOOGLE), emailVerified = false)
            .uiState.value.account

        assertEquals(SignInMethod.GOOGLE, account.signInMethod)
        assertTrue(account.emailVerified)
    }

    @Test
    fun `an account with both providers says so`() {
        val account = viewModel(providers = setOf(SignInProvider.PASSWORD, SignInProvider.GOOGLE))
            .uiState.value.account

        assertEquals(SignInMethod.EMAIL_AND_GOOGLE, account.signInMethod)
    }

    @Test
    fun `an account with no known provider is unknown`() {
        val account = viewModel(providers = emptySet()).uiState.value.account

        assertEquals(SignInMethod.UNKNOWN, account.signInMethod)
    }

    // ── Header ────────────────────────────────────────────────────────────────

    @Test
    fun `the header is filled from the session, with initials for an email account`() {
        val header = viewModel().uiState.value.header

        assertEquals(FakeAuthRepository.DEFAULT_USER.name, header.name)
        assertEquals(FakeAuthRepository.DEFAULT_USER.email, header.email)
        assertEquals("TU", header.face.initials)
        assertNull(header.face.photoUrl)
    }

    @Test
    fun `a Google session's photo becomes the avatar`() {
        val header = viewModel(
            providers = setOf(SignInProvider.GOOGLE),
            user = FakeAuthRepository.DEFAULT_USER.copy(photoUrl = "https://lh3.googleusercontent.com/a/x=s96-c")
        ).uiState.value.header

        assertEquals("https://lh3.googleusercontent.com/a/x=s${AvatarPhoto.SIZE_PX}-c", header.face.photoUrl)
    }

    @Test
    fun `the stored record replaces the session's name and email`() = runTest {
        profiles.fetchProfileResult =
            Result.success(User(id = "uid-1", name = "Alex Rivera", email = "alex@guardband.com"))
        val vm = viewModel()

        advanceUntilIdle()

        assertEquals("Alex Rivera", vm.uiState.value.header.name)
        assertEquals("alex@guardband.com", vm.uiState.value.header.email)
    }

    @Test
    fun `a failed or blank profile read keeps the session's values`() = runTest {
        profiles.fetchProfileResult = Result.failure(AuthError.Network)
        val failed = viewModel()
        advanceUntilIdle()
        assertEquals(FakeAuthRepository.DEFAULT_USER.name, failed.uiState.value.header.name)

        profiles.fetchProfileResult = Result.success(User(id = "uid-1", name = "  ", email = ""))
        val blank = viewModel()
        advanceUntilIdle()
        assertEquals(FakeAuthRepository.DEFAULT_USER.name, blank.uiState.value.header.name)
        assertEquals(FakeAuthRepository.DEFAULT_USER.email, blank.uiState.value.header.email)
    }

    @Test
    fun `no session means no profile read, and the name falls back`() = runTest {
        val vm = viewModel(signedIn = false)
        advanceUntilIdle()

        assertEquals(0, profiles.fetchProfileCalls)
        assertEquals(DeviceViewModel.DEFAULT_USER_NAME, vm.uiState.value.header.name)
    }

    private companion object {
        const val BAND_ID = FakeBandRepository.BAND_ID
    }

    // ── Your phone number (2026-12-10) ───────────────────────────────────────

    private fun kotlinx.coroutines.test.TestScope.eventsOf(vm: DeviceViewModel): List<DeviceEvent> {
        val seen = mutableListOf<DeviceEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        return seen
    }

    @Test
    fun `the row shows the number the Safety tab's ViewModel already holds`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        assertNull(vm.uiState.value.ownPhone)

        vm.onContactsChanged(ContactsUiState(ownPhone = "+639171234567"))
        assertEquals("+639171234567", vm.uiState.value.ownPhone)
    }

    @Test
    fun `a tap opens the editor on the stored number`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onContactsChanged(ContactsUiState(ownPhone = "+639171234567"))
        vm.onPhoneRowClicked()
        assertEquals(listOf<DeviceEvent>(DeviceEvent.ShowPhoneEditor("+639171234567")), events)
    }

    @Test
    fun `Save stores a new number and says so`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onPhoneSubmitted("0917 123 4567")
        advanceUntilIdle()

        assertEquals(listOf<String?>("+639171234567"), phones.saved)
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_PHONE_SAVED), events.last())
        assertFalse(vm.uiState.value.isSavingPhone)
    }

    @Test
    fun `an invalid or unchanged number writes nothing`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onContactsChanged(ContactsUiState(ownPhone = "+639171234567"))

        vm.onPhoneSubmitted("+14155550123")
        vm.onPhoneSubmitted("09171234567")
        vm.onPhoneSubmitted("")
        advanceUntilIdle()

        assertEquals(listOf<String?>(null), phones.saved) // only the blank one: a removal
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_PHONE_INVALID), events.first())
    }

    @Test
    fun `Remove deletes a stored number, and is a no-op with none`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onPhoneRemoveClicked()
        advanceUntilIdle()
        assertTrue(phones.saved.isEmpty())

        vm.onContactsChanged(ContactsUiState(ownPhone = "+639171234567"))
        vm.onPhoneRemoveClicked()
        advanceUntilIdle()
        assertEquals(listOf<String?>(null), phones.saved)
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_PHONE_REMOVED), events.last())
    }

    @Test
    fun `a failed save is worded by its kind`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        phones.saveResult = Result.failure(PhoneError.Unconfirmed)
        vm.onPhoneSubmitted("09171234567")
        advanceUntilIdle()
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_PHONE_UNCONFIRMED), events.last())

        phones.saveResult = Result.failure(PhoneError.Network)
        vm.onPhoneSubmitted("09171234567")
        advanceUntilIdle()
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_NO_CONNECTION), events.last())
    }

    // ── Display name (2026-12-12) ─────────────────────────────────────────────

    @Test
    fun `with none chosen the row shows the first name`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()

        assertNull(vm.uiState.value.displayName)
        assertEquals("Test", vm.uiState.value.shownDisplayName)
    }

    @Test
    fun `a stored display name comes with the profile`() = runTest {
        profiles.fetchProfileResult = Result.success(
            FakeAuthRepository.DEFAULT_USER.copy(displayName = "Bunso")
        )
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals("Bunso", vm.uiState.value.displayName)
        assertEquals("Bunso", vm.uiState.value.shownDisplayName)
        assertEquals("Test", vm.uiState.value.firstName)
    }

    @Test
    fun `a tap opens the editor on what others see`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onDisplayNameRowClicked()
        assertEquals(DeviceEvent.ShowDisplayNameEditor("Test"), events.last())

        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        vm.onDisplayNameRowClicked()
        assertEquals(DeviceEvent.ShowDisplayNameEditor("Bunso"), events.last())
    }

    @Test
    fun `Save stores a tidied name and says so`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onDisplayNameSubmitted("  Big   Al ")
        advanceUntilIdle()

        assertEquals(listOf<String?>("Big Al"), displayNames.saved)
        assertEquals("Big Al", vm.uiState.value.displayName)
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_SAVED), events.last())
        assertFalse(vm.uiState.value.isSavingDisplayName)
    }

    @Test
    fun `the first name, a blank field or the same name again store nothing new`() = runTest {
        val vm = viewModel()
        vm.onDisplayNameSubmitted("Test")
        vm.onDisplayNameSubmitted("   ")
        advanceUntilIdle()
        assertTrue(displayNames.saved.isEmpty())

        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        assertEquals(listOf<String?>("Bunso"), displayNames.saved)
    }

    @Test
    fun `typing the first name over a chosen one goes back to the first name`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()

        vm.onDisplayNameSubmitted("Test")
        advanceUntilIdle()

        assertEquals(listOf("Bunso", null), displayNames.saved)
        assertNull(vm.uiState.value.displayName)
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_RESET), events.last())
    }

    @Test
    fun `clearing the field goes back to the first name`() = runTest {
        val vm = viewModel()
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()

        vm.onDisplayNameSubmitted("")
        advanceUntilIdle()

        assertEquals(listOf("Bunso", null), displayNames.saved)
        assertNull(vm.uiState.value.displayName)
        assertEquals("Test", vm.uiState.value.shownDisplayName)
    }

    @Test
    fun `too long or several lines writes nothing and says why`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        vm.onDisplayNameSubmitted("A".repeat(21))
        vm.onDisplayNameSubmitted("Ana\nCruz")
        advanceUntilIdle()

        assertTrue(displayNames.saved.isEmpty())
        assertEquals(
            listOf<DeviceEvent>(
                DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_TOO_LONG),
                DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_INVALID)
            ),
            events
        )
    }

    @Test
    fun `a failed save keeps the old name and is worded by its kind`() = runTest {
        val vm = viewModel()
        val events = eventsOf(vm)
        displayNames.saveResult = Result.failure(DisplayNameError.Unconfirmed)
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_UNCONFIRMED), events.last())
        assertNull(vm.uiState.value.displayName)

        displayNames.saveResult = Result.failure(DisplayNameError.PermissionDenied)
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_DISPLAY_NAME_REFUSED), events.last())

        displayNames.saveResult = Result.failure(DisplayNameError.Network)
        vm.onDisplayNameSubmitted("Bunso")
        advanceUntilIdle()
        assertEquals(DeviceEvent.ShowMessage(DeviceViewModel.MSG_NO_CONNECTION), events.last())
    }
}
