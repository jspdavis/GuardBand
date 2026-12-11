package com.example.guardband.ui.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where the phone stands for the alert-notifications offer (2026-12-11):
 * allowed, askable, or blocked so that only the settings help. The hard
 * block is "asked before, not granted, rationale false"; Android 12 and
 * below have no prompt at all.
 */
class AlertPermissionTest {

    private fun of(
        allowed: Boolean = false,
        sdkInt: Int = 34,
        granted: Boolean = false,
        askedBefore: Boolean = false,
        rationale: Boolean = false
    ) = AlertPermission.of(allowed, sdkInt, granted, askedBefore, rationale)

    @Test
    fun `allowed wins over everything`() {
        assertEquals(AlertPermission.ALLOWED, of(allowed = true))
        assertEquals(AlertPermission.ALLOWED, of(allowed = true, sdkInt = 30))
        assertEquals(AlertPermission.ALLOWED, of(allowed = true, askedBefore = true))
    }

    @Test
    fun `never asked on Android 13 and up can still ask`() {
        assertEquals(AlertPermission.ASKABLE, of())
        assertEquals(AlertPermission.ASKABLE, of(sdkInt = 33))
    }

    @Test
    fun `refused once, with the rationale flag up, can ask again`() {
        assertEquals(AlertPermission.ASKABLE, of(askedBefore = true, rationale = true))
    }

    @Test
    fun `asked before, not granted and no rationale is a hard block`() {
        assertEquals(AlertPermission.BLOCKED, of(askedBefore = true, rationale = false))
    }

    @Test
    fun `Android 12 and below go straight to the settings`() {
        assertEquals(AlertPermission.BLOCKED, of(sdkInt = 32))
        assertEquals(AlertPermission.BLOCKED, of(sdkInt = 26))
        assertEquals(AlertPermission.BLOCKED, of(sdkInt = 24, askedBefore = true, rationale = true))
    }

    @Test
    fun `granted yet not allowed means the app's notifications were switched off in the settings`() {
        assertEquals(AlertPermission.BLOCKED, of(granted = true))
    }
}
