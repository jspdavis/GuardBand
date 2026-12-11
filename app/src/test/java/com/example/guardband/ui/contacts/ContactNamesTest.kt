package com.example.guardband.ui.contacts

import org.junit.Assert.assertEquals
import org.junit.Test

/** The editor's First / Last fields over the stored name, and a row's initials. */
class ContactNamesTest {

    @Test
    fun `a name splits at its first space`() {
        assertEquals("Maria" to "Santos", ContactNames.split("Maria Santos"))
        assertEquals("Maria" to "de la Cruz", ContactNames.split("Maria de la Cruz"))
        assertEquals("Maria" to "Santos", ContactNames.split("  Maria   Santos "))
    }

    @Test
    fun `one word is all first name, and a blank name is two blanks`() {
        assertEquals("Ana" to "", ContactNames.split("Ana"))
        assertEquals("" to "", ContactNames.split("   "))
    }

    @Test
    fun `joining trims each field and uses one space, or none`() {
        assertEquals("Maria Santos", ContactNames.join(" Maria ", " Santos"))
        assertEquals("Ana", ContactNames.join("Ana", "  "))
        assertEquals("Cruz", ContactNames.join("", "Cruz"))
        assertEquals("", ContactNames.join(" ", ""))
    }

    @Test
    fun `a split name joins back to the same name`() {
        for (name in listOf("Maria Santos", "Maria de la Cruz", "Ana")) {
            val (first, last) = ContactNames.split(name)
            assertEquals(name, ContactNames.join(first, last))
        }
    }

    @Test
    fun `initials are the first and last words' first letters, upper-cased`() {
        assertEquals("MS", ContactNames.initials("Maria Santos"))
        assertEquals("MC", ContactNames.initials("maria de la cruz"))
        assertEquals("A", ContactNames.initials("ana"))
        assertEquals("", ContactNames.initials("  "))
    }

    @Test
    fun `an initial is never half a character`() {
        assertEquals("😀", ContactNames.initials("😀"))
    }
}
