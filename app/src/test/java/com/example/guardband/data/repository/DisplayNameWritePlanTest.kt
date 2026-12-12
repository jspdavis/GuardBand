package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account's display name (2026-12-12): what may be stored, and the one write with its copies. */
class DisplayNameWritePlanTest {

    @Test
    fun `a name is trimmed and its inner spaces collapsed`() {
        assertEquals(DisplayNameWritePlan.Input.Store("Big Al"), DisplayNameWritePlan.inputOf("  Big   Al "))
        assertEquals(DisplayNameWritePlan.Input.Store("Bunso"), DisplayNameWritePlan.inputOf("Bunso"))
    }

    @Test
    fun `blank goes back to the first name`() {
        assertEquals(DisplayNameWritePlan.Input.Reset, DisplayNameWritePlan.inputOf(null))
        assertEquals(DisplayNameWritePlan.Input.Reset, DisplayNameWritePlan.inputOf(""))
        assertEquals(DisplayNameWritePlan.Input.Reset, DisplayNameWritePlan.inputOf("   "))
    }

    @Test
    fun `twenty characters is the most, counted after tidying`() {
        assertEquals(DisplayNameWritePlan.Input.Store("a".repeat(20)), DisplayNameWritePlan.inputOf("a".repeat(20)))
        assertEquals(DisplayNameWritePlan.Input.Store("a".repeat(20)), DisplayNameWritePlan.inputOf("  " + "a".repeat(20) + "  "))
        assertEquals(DisplayNameWritePlan.Input.TooLong, DisplayNameWritePlan.inputOf("a".repeat(21)))
    }

    @Test
    fun `a line break or a tab inside is refused, at the ends it is trimmed`() {
        assertEquals(DisplayNameWritePlan.Input.Invalid, DisplayNameWritePlan.inputOf("Ana\nCruz"))
        assertEquals(DisplayNameWritePlan.Input.Invalid, DisplayNameWritePlan.inputOf("Ana\tCruz"))
        assertEquals(DisplayNameWritePlan.Input.Store("Ana"), DisplayNameWritePlan.inputOf("Ana\n"))
    }

    @Test
    fun `emoji and accents are kept`() {
        assertEquals(DisplayNameWritePlan.Input.Store("Niño ⭐"), DisplayNameWritePlan.inputOf("Niño ⭐"))
    }

    @Test
    fun `a stored value the app would not store reads as none`() {
        assertEquals("Bunso", DisplayNameWritePlan.storedForm("Bunso"))
        assertEquals("Big Al", DisplayNameWritePlan.storedForm(" Big  Al "))
        assertNull(DisplayNameWritePlan.storedForm(null))
        assertNull(DisplayNameWritePlan.storedForm("  "))
        assertNull(DisplayNameWritePlan.storedForm(42L))
        assertNull(DisplayNameWritePlan.storedForm("a".repeat(21)))
        assertNull(DisplayNameWritePlan.storedForm("Ana\nCruz"))
    }

    @Test
    fun `one write carries the private value and every Circle's copy`() {
        assertEquals(
            mapOf(
                "users/uid-1/displayName" to "Bunso",
                "circles/bandW0001/members/uid-1/displayName" to "Bunso",
                "circles/bandX0002/members/uid-1/displayName" to "Bunso"
            ),
            DisplayNameWritePlan.paths("uid-1", "Bunso", listOf("bandW0001", "bandX0002"))
        )
    }

    @Test
    fun `going back to the first name removes every copy`() {
        assertEquals(
            mapOf(
                "users/uid-1/displayName" to null,
                "circles/bandW0001/members/uid-1/displayName" to null
            ),
            DisplayNameWritePlan.paths("uid-1", null, listOf("bandW0001"))
        )
    }

    @Test
    fun `with no Circle only the private value is written`() {
        assertEquals(
            mapOf("users/uid-1/displayName" to "Bunso"),
            DisplayNameWritePlan.paths("uid-1", "Bunso", emptyList())
        )
    }
}
