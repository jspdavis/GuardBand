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
}
