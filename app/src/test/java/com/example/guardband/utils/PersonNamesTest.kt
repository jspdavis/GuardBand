package com.example.guardband.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonNamesTest {

    @Test
    fun `the first word of a full name`() {
        assertEquals("Ana", PersonNames.firstName("Ana Cruz"))
        assertEquals("Ana", PersonNames.firstName("  Ana   Maria\tCruz "))
    }

    @Test
    fun `one word is the whole name`() {
        assertEquals("Ben", PersonNames.firstName("Ben"))
    }

    @Test
    fun `nothing is an empty string`() {
        assertEquals("", PersonNames.firstName(null))
        assertEquals("", PersonNames.firstName(""))
        assertEquals("", PersonNames.firstName("   "))
    }

    // ── Display names (2026-12-12) ────────────────────────────────────────────

    @Test
    fun `a chosen display name is shown as chosen, else the first name`() {
        assertEquals("Big Al", PersonNames.shown("Big Al", "Alberto Cruz"))
        assertEquals("Bunso", PersonNames.shown("  Bunso ", "Ana Cruz"))
        assertEquals("Ana", PersonNames.shown(null, "Ana Cruz"))
        assertEquals("Ana", PersonNames.shown("   ", "Ana Cruz"))
        assertEquals("", PersonNames.shown(null, null))
    }

    @Test
    fun `labels use display names, and only matching first names get an initial`() {
        assertEquals(
            listOf("Ana C.", "Ana R.", "Bunso"),
            PersonNames.shortLabels(
                listOf("Ana Cruz", "Ana Reyes", "Ana Santos"),
                listOf(null, null, "Bunso")
            )
        )
    }

    @Test
    fun `a chosen display name is never changed, even when a first name matches it`() {
        assertEquals(
            listOf("Ana C.", "Ana"),
            PersonNames.shortLabels(listOf("Ana Cruz", "Maria Reyes"), listOf(null, "Ana"))
        )
    }

    @Test
    fun `the one-list form is the two-list form with no display names`() {
        val names = listOf("Ana Cruz", "Ana Reyes", "Ben")
        assertEquals(PersonNames.shortLabels(names, listOf(null, null, null)), PersonNames.shortLabels(names))
        assertEquals(listOf("Ana C.", "Ana R.", "Ben"), PersonNames.shortLabels(names))
    }
}
