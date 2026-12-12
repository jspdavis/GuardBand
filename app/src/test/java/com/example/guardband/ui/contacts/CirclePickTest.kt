package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Add from your Circle's rules (Stitch, 2026-12-12): Added, the room left, what Add sends. */
class CirclePickTest {

    private val ana = CircleCandidate("g1", "Ana", "+639171234561")
    private val ben = CircleCandidate("g2", "Ben", "+639171234562")
    private val cy = CircleCandidate("g3", "Cy", "+639171234563")

    private fun contact(id: String, phone: String) = EmergencyContact(id = id, name = "Contact $id", phone = phone)

    @Test
    fun `a guardian whose number is already a contact is Added, in any spelling, and cannot be picked`() {
        val contacts = listOf(contact("a", "09171234561"))

        val rows = CirclePick.rows(listOf(ana, ben), contacts, picked = setOf("g1"))

        assertTrue(rows[0].added)
        assertFalse(rows[0].checked)
        assertFalse(rows[0].enabled)
        assertFalse(rows[1].added)
        assertTrue(rows[1].enabled)
        assertEquals(emptyList<CircleCandidate>(), CirclePick.picked(rows))
    }

    @Test
    fun `with no contacts every guardian can be picked, up to three`() {
        val rows = CirclePick.rows(listOf(ana, ben, cy), emptyList(), picked = setOf("g1", "g3"))

        assertEquals(listOf(true, false, true), rows.map { it.checked })
        assertTrue(rows.all { it.enabled })
        assertEquals(listOf(ana, cy), CirclePick.picked(rows))
        assertFalse(CirclePick.isFull(rows, emptyList()))
    }

    @Test
    fun `once the picks fill the room the others are off and the dialog says why`() {
        val contacts = listOf(contact("a", "+639170000001"), contact("b", "+639170000002"))

        val rows = CirclePick.rows(listOf(ana, ben, cy), contacts, picked = setOf("g2"))

        assertEquals(1, CirclePick.room(contacts))
        assertEquals(listOf(false, true, false), rows.map { it.enabled })
        assertTrue(rows[1].checked)
        assertTrue(CirclePick.isFull(rows, contacts))
    }

    @Test
    fun `a picked row can always be unpicked`() {
        val contacts = listOf(contact("a", "+639170000001"), contact("b", "+639170000002"))

        val rows = CirclePick.rows(listOf(ana, ben), contacts, picked = setOf("g1"))

        assertTrue(rows[0].checked)
        assertTrue(rows[0].enabled)
        assertFalse(rows[1].enabled)
    }

    @Test
    fun `when every other guardian is Added the full line stays hidden`() {
        val contacts = listOf(contact("a", "+639171234562"), contact("b", "+639170000002"))

        val rows = CirclePick.rows(listOf(ana, ben), contacts, picked = setOf("g1"))

        assertFalse(CirclePick.isFull(rows, contacts))
    }

    @Test
    fun `room never goes below zero over the cap`() {
        val four = (1..4).map { contact("$it", "+63917000000$it") }

        assertEquals(0, CirclePick.room(four))
        assertTrue(CirclePick.rows(listOf(ana), four, emptySet()).none { it.enabled })
    }
}
