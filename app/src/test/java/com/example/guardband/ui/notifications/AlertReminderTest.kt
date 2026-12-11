package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Track's alert reminder (Batch B, 2026-12-11): who sees it, and what it says. */
class AlertReminderTest {

    private val me = "me"

    private fun circle(id: String, owner: String, name: String, primary: List<String>) = Circle(
        id = id,
        ownerUid = owner,
        ownerName = name,
        bandId = id,
        memberCount = 2,
        primaryUids = primary
    )

    private val ana = circle("band-ana", "ana", "Ana Cruz", listOf(me))
    private val ben = circle("band-ben", "ben", "Ben Santos", listOf(me))
    private val anaSupporting = circle("band-ana", "ana", "Ana Cruz", listOf("someone-else"))

    private fun of(
        circles: List<Circle>,
        switchOn: Boolean = false,
        allowed: Boolean = true,
        permission: AlertPermission? = null,
        uid: String? = me
    ) = AlertReminder.of(uid, circles, switchOn, allowed, permission)

    @Test
    fun `a primary guardian with the switch off sees it, naming the wearer`() {
        assertEquals(AlertReminder("Ana", blocked = false), of(listOf(ana)))
    }

    @Test
    fun `a primary guardian with the switch on but the phone blocking sees it`() {
        assertEquals(AlertReminder("Ana", blocked = false), of(listOf(ana), switchOn = true, allowed = false))
    }

    @Test
    fun `a primary guardian with the switch on and the phone allowing sees nothing`() {
        assertNull(of(listOf(ana), switchOn = true, allowed = true))
    }

    @Test
    fun `a supporting guardian never sees it`() {
        assertNull(of(listOf(anaSupporting)))
        assertNull(of(listOf(anaSupporting), switchOn = true, allowed = false))
    }

    @Test
    fun `no Circles, no reminder`() {
        assertNull(of(emptyList()))
    }

    @Test
    fun `no account, no reminder`() {
        assertNull(of(listOf(ana), uid = null))
    }

    @Test
    fun `a wearer is never reminded about its own Circle`() {
        val own = circle("band-me", me, "Me Myself", listOf(me))
        assertNull(of(listOf(own)))
    }

    @Test
    fun `primary for two wearers names neither`() {
        assertEquals(AlertReminder("", blocked = false), of(listOf(ana, ben)))
    }

    @Test
    fun `primary for one wearer and supporting for another names the one`() {
        val benSupporting = circle("band-ben", "ben", "Ben Santos", emptyList())
        assertEquals("Ana", of(listOf(ana, benSupporting))?.wearerName)
    }

    @Test
    fun `a blocked phone makes the fix Open settings`() {
        assertTrue(of(listOf(ana), allowed = false, permission = AlertPermission.BLOCKED)!!.blocked)
    }

    @Test
    fun `an askable phone, or one not checked yet, keeps Turn on`() {
        assertFalse(of(listOf(ana), allowed = false, permission = AlertPermission.ASKABLE)!!.blocked)
        assertFalse(of(listOf(ana), allowed = false, permission = null)!!.blocked)
    }

    @Test
    fun `a stale blocked answer with the phone now allowing is Turn on, not Open settings`() {
        // The switch is what is off: turning it on needs no settings page.
        assertFalse(of(listOf(ana), allowed = true, permission = AlertPermission.BLOCKED)!!.blocked)
    }
}
