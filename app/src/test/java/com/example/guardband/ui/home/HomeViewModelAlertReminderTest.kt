package com.example.guardband.ui.home

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.testing.FakeAlertNotificationPrefs
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakePrimaryPromptStore
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.notifications.AlertOffer
import com.example.guardband.ui.notifications.AlertPermission
import com.example.guardband.ui.notifications.AlertReminder
import com.example.guardband.ui.notifications.PanicAlarmSignals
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
 * Track's alert reminder as the Home host keeps it (Batch B, 2026-12-11):
 * primary guardians only, while alert notifications are off or blocked,
 * re-checked on resume, and a tap that goes through the offer's
 * [com.example.guardband.ui.notifications.AlertOfferFlow.fix]. The rule
 * itself is [com.example.guardband.ui.notifications.AlertReminderTest]'s.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelAlertReminderTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val uid = FakeAuthRepository.DEFAULT_USER.id
    private val profiles = FakeUserProfileRepository().apply {
        recordedConsent[uid] = UserProfileRepository.CONSENT_VERSION
        roles[uid] = UserRole.GUARDIAN
    }
    private val circles = FakeCircleRepository(currentUid = uid)
    private val alertPrefs = FakeAlertNotificationPrefs()
    private var notificationsAllowed = true
    private val store = FakePrimaryPromptStore()

    private class Opened(val vm: HomeViewModel, val events: List<HomeEvent>) {
        val reminder: AlertReminder? get() = vm.alertReminder.value
        val offer: AlertOffer? get() = vm.alertOffer.value
    }

    private fun TestScope.open(): Opened {
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true),
            profiles,
            circles,
            FakePendingInviteStore(),
            bandSelectionStore = FakeBandSelectionStore(null),
            panicSignals = PanicAlarmSignals(),
            alertPrefs = alertPrefs,
            notificationsAllowed = { notificationsAllowed },
            primaryPrompts = store
        )
        val seen = mutableListOf<HomeEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { seen += it } }
        advanceUntilIdle()
        return Opened(vm, seen)
    }

    private fun anaCircle(primary: Boolean) = Circle(
        id = "band-ana",
        ownerUid = "ana-uid",
        ownerName = "Ana Cruz",
        bandId = "band-ana",
        memberCount = 2,
        primaryUids = if (primary) listOf(uid) else emptyList()
    )

    private fun circlesAre(vararg list: Circle) {
        circles.circlesFlow.value = Result.success(list.toList())
    }

    /** A primary guardian whose promotion was already asked about: only the reminder is left. */
    private fun alreadyAsked() {
        store.setSeen(uid, setOf("band-ana"))
        circlesAre(anaCircle(primary = true))
    }

    // ── Who sees it ───────────────────────────────────────────────────────────

    @Test
    fun `a primary guardian with alerts off sees the reminder, naming the wearer`() = runTest {
        alreadyAsked()
        val opened = open()

        assertEquals(HomeGateState.OPEN, opened.vm.gate.value)
        assertNull(opened.offer)
        assertEquals(AlertReminder("Ana", blocked = false), opened.reminder)
    }

    @Test
    fun `a supporting guardian sees no reminder`() = runTest {
        circlesAre(anaCircle(primary = false))
        val opened = open()

        assertNull(opened.reminder)
    }

    @Test
    fun `alerts on and allowed show no reminder`() = runTest {
        alertPrefs.watchEnabled = true
        alreadyAsked()
        val opened = open()

        assertNull(opened.reminder)
    }

    @Test
    fun `the switch on but the phone blocking shows the reminder, with Open settings once checked`() = runTest {
        alertPrefs.watchEnabled = true
        notificationsAllowed = false
        alreadyAsked()
        val opened = open()
        assertEquals(AlertReminder("Ana", blocked = false), opened.reminder)

        opened.vm.onNotificationsChecked(AlertPermission.BLOCKED)

        assertEquals(AlertReminder("Ana", blocked = true), opened.reminder)
    }

    @Test
    fun `nothing shows before the gate opens`() = runTest {
        profiles.recordedConsent.remove(uid)
        alreadyAsked()
        val opened = open()

        assertTrue(opened.events.contains(HomeEvent.RequireConsent))
        opened.vm.onNotificationsChecked(AlertPermission.ASKABLE)
        assertNull(opened.reminder)
    }

    @Test
    fun `stepping down as primary takes the reminder away`() = runTest {
        alreadyAsked()
        val opened = open()
        assertEquals("Ana", opened.reminder?.wearerName)

        circlesAre(anaCircle(primary = false))
        advanceUntilIdle()

        assertNull(opened.reminder)
    }

    @Test
    fun `a promotion while the app is open brings the reminder with the offer`() = runTest {
        circlesAre(anaCircle(primary = false))
        val opened = open()
        assertNull(opened.reminder)

        circlesAre(anaCircle(primary = true))
        advanceUntilIdle()

        assertEquals(AlertOffer.Primary("Ana"), opened.offer)
        assertEquals(AlertReminder("Ana", blocked = false), opened.reminder)
    }

    // ── Not now, then Track ───────────────────────────────────────────────────

    /**
     * The case the reminder exists for: the promotion dialog's Not now, then
     * Track. No dialog comes back, on this open or the next, and the
     * reminder is what Track shows until alerts are fixed.
     */
    @Test
    fun `Not now on the promotion, then Track shows the reminder and no dialog`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()
        assertEquals(AlertOffer.Primary("Ana"), opened.offer)

        opened.vm.onAlertOfferDismissed(AlertOffer.Primary("Ana"))

        assertNull(opened.offer)
        assertFalse(alertPrefs.watchEnabled)
        assertEquals(AlertReminder("Ana", blocked = false), opened.reminder)

        // The app opened again later, straight onto Track.
        val reopened = open()
        reopened.vm.onNotificationsChecked(AlertPermission.ASKABLE)
        assertNull(reopened.offer)
        assertEquals(AlertReminder("Ana", blocked = false), reopened.reminder)
    }

    // ── Re-checked on resume ──────────────────────────────────────────────────

    @Test
    fun `notifications allowed in the phone's settings hide the reminder on resume`() = runTest {
        alertPrefs.watchEnabled = true
        notificationsAllowed = false
        alreadyAsked()
        val opened = open()
        opened.vm.onNotificationsChecked(AlertPermission.BLOCKED)
        assertEquals(AlertReminder("Ana", blocked = true), opened.reminder)

        notificationsAllowed = true
        opened.vm.onNotificationsChecked(AlertPermission.ALLOWED)

        assertNull(opened.reminder)
    }

    @Test
    fun `notifications turned off in the phone's settings bring it back on resume`() = runTest {
        alertPrefs.watchEnabled = true
        alreadyAsked()
        val opened = open()
        assertNull(opened.reminder)

        notificationsAllowed = false
        opened.vm.onNotificationsChecked(AlertPermission.BLOCKED)

        assertEquals(AlertReminder("Ana", blocked = true), opened.reminder)
    }

    // ── The tap reuses the offer's flow ───────────────────────────────────────

    @Test
    fun `a tap with notifications allowed turns the switch on and starts the watch`() = runTest {
        alreadyAsked()
        val opened = open()
        opened.vm.onNotificationsChecked(AlertPermission.ALLOWED)

        opened.vm.onAlertReminderClicked()

        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.contains(HomeEvent.StartAlertWatch))
        assertNull(opened.reminder)
        assertNull(opened.offer)
    }

    @Test
    fun `a tap that can ask requests the permission, and a grant ends the reminder`() = runTest {
        notificationsAllowed = false
        alreadyAsked()
        val opened = open()
        opened.vm.onNotificationsChecked(AlertPermission.ASKABLE)

        opened.vm.onAlertReminderClicked()

        assertTrue(alertPrefs.watchEnabled)
        assertTrue(alertPrefs.permissionRequested)
        assertTrue(opened.events.contains(HomeEvent.RequestNotificationPermission))
        assertEquals(AlertReminder("Ana", blocked = false), opened.reminder)

        notificationsAllowed = true
        opened.vm.onNotificationPermissionResult(true)

        assertTrue(opened.events.contains(HomeEvent.StartAlertWatch))
        assertNull(opened.reminder)
    }

    @Test
    fun `a refused prompt keeps the reminder, and no dialog appears`() = runTest {
        notificationsAllowed = false
        alreadyAsked()
        val opened = open()
        opened.vm.onNotificationsChecked(AlertPermission.ASKABLE)
        opened.vm.onAlertReminderClicked()

        opened.vm.onNotificationPermissionResult(false)
        opened.vm.onNotificationsChecked(AlertPermission.BLOCKED)

        assertNull(opened.offer)
        assertEquals(AlertReminder("Ana", blocked = true), opened.reminder)
    }

    @Test
    fun `a tap on a blocked phone opens the settings`() = runTest {
        notificationsAllowed = false
        alreadyAsked()
        val opened = open()
        opened.vm.onNotificationsChecked(AlertPermission.BLOCKED)

        opened.vm.onAlertReminderClicked()

        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.contains(HomeEvent.OpenNotificationSettings))
        assertFalse(opened.events.contains(HomeEvent.RequestNotificationPermission))
        // Still shown until the phone says otherwise on the way back.
        assertEquals(AlertReminder("Ana", blocked = true), opened.reminder)
    }

    @Test
    fun `a tap while the promotion dialog is up does nothing`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()
        assertEquals(AlertOffer.Primary("Ana"), opened.offer)

        opened.vm.onAlertReminderClicked()

        assertFalse(alertPrefs.watchEnabled)
        assertTrue(opened.events.isEmpty())
    }

    @Test
    fun `a host built without the offer's stores never reminds`() = runTest {
        alreadyAsked()
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true), profiles, circles, FakePendingInviteStore(),
            panicSignals = PanicAlarmSignals()
        )
        advanceUntilIdle()
        vm.onNotificationsChecked(AlertPermission.ASKABLE)
        vm.onAlertReminderClicked()

        assertEquals(HomeGateState.OPEN, vm.gate.value)
        assertNull(vm.alertReminder.value)
    }
}
