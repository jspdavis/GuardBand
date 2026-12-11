package com.example.guardband.ui.notifications

import com.example.guardband.testing.FakeAlertNotificationPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The alert-notifications offer's rules (2026-12-11), shared by onboarding
 * and the Home host. Onboarding's own tests drive the same paths through its
 * ViewModel; these add what is new with Batch A: the offer drawn blocked from
 * the start (a hard block), the asked-before mark, and the tap-to-fix entry.
 */
class AlertOfferFlowTest {

    private val prefs = FakeAlertNotificationPrefs()
    private var allowed = false
    private val shown = mutableListOf<AlertOffer?>()
    private val effects = mutableListOf<AlertOfferEffect>()
    private var continued = 0

    private val flow = AlertOfferFlow(
        prefs = prefs,
        notificationsAllowed = { allowed },
        onOffer = { shown += it },
        effects = { effects += it }
    )

    private val primary = AlertOffer.Primary("Ana")

    private fun offer() = flow.offer(primary) { continued++ }

    @Test
    fun `an offer shows when the switch is off, and waits`() {
        allowed = true
        offer()

        assertEquals(primary, flow.current)
        assertEquals(listOf<AlertOffer?>(primary), shown)
        assertEquals(0, continued)
    }

    @Test
    fun `nothing shows when the switch is on and allowed`() {
        prefs.watchEnabled = true
        allowed = true
        offer()

        assertNull(flow.current)
        assertTrue(shown.isEmpty())
        assertEquals(1, continued)
    }

    @Test
    fun `the switch on but the phone blocking still shows`() {
        prefs.watchEnabled = true
        offer()

        assertEquals(primary, flow.current)
    }

    @Test
    fun `an offer drawn blocked opens the settings at once, with the switch on`() {
        offer()
        flow.accept(canAskPermission = false, shownBlocked = true)

        assertEquals(listOf(AlertOfferEffect.OPEN_SETTINGS), effects)
        assertTrue(prefs.watchEnabled)
        assertFalse(prefs.permissionRequested)
        assertNull(flow.current)
        assertEquals(1, continued)
        // Straight to the settings: no second "Notifications are off" dialog.
        assertFalse(AlertOffer.Blocked in shown)
    }

    @Test
    fun `asking for the permission marks it asked before`() {
        offer()
        flow.accept(canAskPermission = true)

        assertEquals(listOf(AlertOfferEffect.REQUEST_PERMISSION), effects)
        assertTrue(prefs.permissionRequested)
        assertNull(flow.current)
        assertEquals(0, continued)
    }

    @Test
    fun `a grant starts the watch and goes on`() {
        offer()
        flow.accept(canAskPermission = true)
        flow.onPermissionResult(granted = true)

        assertEquals(listOf(AlertOfferEffect.REQUEST_PERMISSION, AlertOfferEffect.START_WATCH), effects)
        assertEquals(1, continued)
    }

    @Test
    fun `a refusal shows the blocked dialog, whose button opens the settings`() {
        offer()
        flow.accept(canAskPermission = true)
        flow.onPermissionResult(granted = false)
        assertEquals(AlertOffer.Blocked, flow.current)

        flow.accept(canAskPermission = false)
        assertEquals(AlertOfferEffect.OPEN_SETTINGS, effects.last())
        assertEquals(1, continued)
    }

    @Test
    fun `Not now changes nothing and goes on`() {
        offer()
        flow.dismissed(primary)

        assertFalse(prefs.watchEnabled)
        assertTrue(effects.isEmpty())
        assertNull(flow.current)
        assertEquals(1, continued)
    }

    @Test
    fun `a dismissal for an offer no longer on screen is ignored`() {
        offer()
        flow.accept(canAskPermission = false)
        assertEquals(AlertOffer.Blocked, flow.current)

        flow.dismissed(primary)
        assertEquals(AlertOffer.Blocked, flow.current)
        assertEquals(0, continued)
    }

    @Test
    fun `a fix with no dialog follows the phone's state`() {
        flow.fix(AlertPermission.ALLOWED)
        flow.fix(AlertPermission.ASKABLE)
        flow.fix(AlertPermission.BLOCKED)

        assertEquals(
            listOf(AlertOfferEffect.START_WATCH, AlertOfferEffect.REQUEST_PERMISSION, AlertOfferEffect.OPEN_SETTINGS),
            effects
        )
        assertTrue(prefs.watchEnabled)
        assertTrue(prefs.permissionRequested)
        assertTrue(shown.isEmpty())
    }

    @Test
    fun `a fix waits while a dialog is up`() {
        offer()
        flow.fix(AlertPermission.ALLOWED)

        assertTrue(effects.isEmpty())
        assertEquals(primary, flow.current)
    }
}
