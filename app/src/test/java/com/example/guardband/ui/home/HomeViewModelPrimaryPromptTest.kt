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
 * The Home host's offer on a promotion to primary guardian (Batch A,
 * 2026-12-11): asked once per promotion, whether it happened while the app
 * was open or closed, only once the gate is open, and only while alert
 * notifications are off or blocked. The offer's own buttons are
 * [com.example.guardband.ui.notifications.AlertOfferFlowTest]'s; these check
 * the host's wiring to them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelPrimaryPromptTest {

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

    @Test
    fun `a promotion while the app is open offers alert notifications, naming the wearer`() = runTest {
        circlesAre(anaCircle(primary = false))
        val opened = open()
        assertEquals(HomeGateState.OPEN, opened.vm.gate.value)
        assertNull(opened.offer)

        circlesAre(anaCircle(primary = true))
        advanceUntilIdle()

        assertEquals(AlertOffer.Primary("Ana"), opened.offer)
        assertEquals(setOf("band-ana"), store.seen(uid))
    }

    @Test
    fun `a promotion made while the app was closed is offered on the next open`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()

        assertEquals(AlertOffer.Primary("Ana"), opened.offer)
    }

    @Test
    fun `a promotion already asked about is not asked again on the next launch`() = runTest {
        circlesAre(anaCircle(primary = true))
        val first = open()
        first.vm.onAlertOfferDismissed(AlertOffer.Primary("Ana"))
        assertNull(first.offer)

        val second = open()
        assertNull(second.offer)
    }

    @Test
    fun `Not now is not undone by the Circle record changing again`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()
        opened.vm.onAlertOfferDismissed(AlertOffer.Primary("Ana"))

        circlesAre(anaCircle(primary = true).copy(memberCount = 3))
        advanceUntilIdle()

        assertNull(opened.offer)
    }

    @Test
    fun `with alert notifications on and allowed nothing shows, but the promotion is marked`() = runTest {
        alertPrefs.watchEnabled = true
        circlesAre(anaCircle(primary = true))
        val opened = open()
        assertNull(opened.offer)
        assertEquals(setOf("band-ana"), store.seen(uid))

        // Turned off months later: no stale "made you a primary guardian".
        alertPrefs.watchEnabled = false
        assertNull(open().offer)
    }

    @Test
    fun `the switch on but the phone blocking still offers`() = runTest {
        alertPrefs.watchEnabled = true
        notificationsAllowed = false
        circlesAre(anaCircle(primary = true))

        assertEquals(AlertOffer.Primary("Ana"), open().offer)
    }

    @Test
    fun `made supporting and then primary again asks again`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()
        opened.vm.onAlertOfferDismissed(AlertOffer.Primary("Ana"))

        circlesAre(anaCircle(primary = false))
        advanceUntilIdle()
        assertEquals(emptySet<String>(), store.seen(uid))

        circlesAre(anaCircle(primary = true))
        advanceUntilIdle()
        assertEquals(AlertOffer.Primary("Ana"), opened.offer)
    }

    @Test
    fun `nothing is offered or marked before the gate opens`() = runTest {
        profiles.recordedConsent.remove(uid)
        circlesAre(anaCircle(primary = true))
        val opened = open()

        assertTrue(opened.events.contains(HomeEvent.RequireConsent))
        assertNull(opened.offer)
        assertEquals(emptySet<String>(), store.seen(uid))
    }

    @Test
    fun `a supporting guardian is never offered this`() = runTest {
        circlesAre(anaCircle(primary = false))

        assertNull(open().offer)
    }

    @Test
    fun `a second promotion while the dialog is up does not stack, and is marked`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()

        val ben = Circle(
            id = "band-ben", ownerUid = "ben-uid", ownerName = "Ben", bandId = "band-ben",
            primaryUids = listOf(uid)
        )
        circlesAre(anaCircle(primary = true), ben)
        advanceUntilIdle()

        assertEquals(AlertOffer.Primary("Ana"), opened.offer)
        assertEquals(setOf("band-ana", "band-ben"), store.seen(uid))
    }

    @Test
    fun `Turn on with notifications allowed starts the watch`() = runTest {
        circlesAre(anaCircle(primary = true))
        val opened = open()
        opened.vm.onAlertOfferAccepted(canAskPermission = false)

        assertTrue(alertPrefs.watchEnabled)
        assertTrue(opened.events.contains(HomeEvent.StartAlertWatch))
        assertNull(opened.offer)
    }

    @Test
    fun `Turn on that can ask requests the permission and marks it asked`() = runTest {
        notificationsAllowed = false
        circlesAre(anaCircle(primary = true))
        val opened = open()
        opened.vm.onAlertOfferAccepted(canAskPermission = true)

        assertTrue(opened.events.contains(HomeEvent.RequestNotificationPermission))
        assertTrue(alertPrefs.permissionRequested)

        notificationsAllowed = true
        opened.vm.onNotificationPermissionResult(granted = true)
        assertTrue(opened.events.contains(HomeEvent.StartAlertWatch))
    }

    @Test
    fun `after a hard block the dialog's Open settings goes straight there`() = runTest {
        notificationsAllowed = false
        alertPrefs.permissionRequested = true
        circlesAre(anaCircle(primary = true))
        val opened = open()
        opened.vm.onAlertOfferAccepted(canAskPermission = false, shownBlocked = true)

        assertTrue(opened.events.contains(HomeEvent.OpenNotificationSettings))
        assertFalse(opened.events.contains(HomeEvent.RequestNotificationPermission))
        assertNull(opened.offer)
        assertTrue(alertPrefs.watchEnabled)
    }

    @Test
    fun `a host built without the offer's stores never offers`() = runTest {
        circlesAre(anaCircle(primary = true))
        val vm = HomeViewModel(
            FakeAuthRepository(signedIn = true, emailVerified = true), profiles, circles, FakePendingInviteStore(),
            panicSignals = PanicAlarmSignals()
        )
        advanceUntilIdle()

        assertEquals(HomeGateState.OPEN, vm.gate.value)
        assertNull(vm.alertOffer.value)
    }
}
