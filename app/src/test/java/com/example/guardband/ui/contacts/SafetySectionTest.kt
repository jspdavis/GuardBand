package com.example.guardband.ui.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Safety tab's pills: which panels each shows, and where Track's Manage lands. */
class SafetySectionTest {

    private fun panels(
        section: SafetySection,
        noBand: Boolean = false,
        hasContacts: Boolean = false,
        ownCircle: Boolean = true,
        guardsAny: Boolean = false
    ) = SafetyPanels.of(section, noBand, hasContacts, ownCircle, guardsAny)

    @Test
    fun `the tab opens on Circles`() {
        assertEquals(SafetySection.CIRCLES, SafetySection.DEFAULT)
        assertEquals(SafetySection.CIRCLES, SafetySection.fromName(null))
        assertEquals(SafetySection.CIRCLES, SafetySection.fromName("GONE"))
        assertEquals(SafetySection.WATCHING, SafetySection.fromName("WATCHING"))
    }

    @Test
    fun `Circles shows a wearer's guardians and nothing else`() {
        assertEquals(
            SafetyPanels(noBand = false, watchers = true, texted = false, guarding = false, watchingEmpty = false),
            panels(SafetySection.CIRCLES, guardsAny = true, hasContacts = true)
        )
    }

    @Test
    fun `Circles without a band offers pairing instead`() {
        val shown = panels(SafetySection.CIRCLES, noBand = true, ownCircle = false)
        assertTrue(shown.noBand)
        assertFalse(shown.watchers)
    }

    @Test
    fun `Circles waits for the Circle before showing guardians`() {
        assertFalse(panels(SafetySection.CIRCLES, ownCircle = false).watchers)
    }

    @Test
    fun `Contacts shows the texted list, with a band`() {
        assertEquals(
            SafetyPanels(noBand = false, watchers = false, texted = true, guarding = false, watchingEmpty = false),
            panels(SafetySection.CONTACTS)
        )
    }

    @Test
    fun `Contacts without a band shows pairing, and an old list only if it holds anything`() {
        val none = panels(SafetySection.CONTACTS, noBand = true)
        assertTrue(none.noBand)
        assertFalse(none.texted)

        val old = panels(SafetySection.CONTACTS, noBand = true, hasContacts = true)
        assertTrue(old.noBand)
        assertTrue(old.texted)
    }

    @Test
    fun `Watching lists the guarded Circles, else its empty state`() {
        val guarding = panels(SafetySection.WATCHING, guardsAny = true)
        assertTrue(guarding.guarding)
        assertFalse(guarding.watchingEmpty)

        val nobody = panels(SafetySection.WATCHING, noBand = true)
        assertFalse(nobody.guarding)
        assertTrue(nobody.watchingEmpty)
        assertFalse(nobody.noBand)
    }

    @Test
    fun `Track's Manage opens Circles for the own Circle and Watching for another`() {
        val owned = listOf("band-own")
        assertEquals(SafetySection.CIRCLES, SafetySection.forCircle("band-own", owned))
        assertEquals(SafetySection.WATCHING, SafetySection.forCircle("band-other", owned))
        assertEquals(SafetySection.WATCHING, SafetySection.forCircle("band-other", emptyList()))
    }
}
