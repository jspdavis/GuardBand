package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.SafetyContactRules.Check
import com.example.guardband.data.repository.SafetyContactRules.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [SafetyContactRules]: the number, the name, the cap and duplicates. */
class SafetyContactRulesTest {

    private fun contact(id: String, phone: String, name: String = "Ana") =
        EmergencyContact(id = id, name = name, phone = phone)

    // ── Numbers ───────────────────────────────────────────────────────────────

    @Test
    fun `every accepted spelling of a PH mobile is stored as +639`() {
        listOf("09171234567", "9171234567", "639171234567", "+639171234567").forEach {
            assertEquals(it, "+639171234567", SafetyContactRules.normalizePhone(it))
        }
    }

    @Test
    fun `spaces, hyphens, parentheses and dots are ignored`() {
        listOf("0917 123 4567", "(0917) 123-4567", "+63 917.123.4567", " 0917-123-4567 ").forEach {
            assertEquals(it, "+639171234567", SafetyContactRules.normalizePhone(it))
        }
    }

    @Test
    fun `numbers that are not PH mobiles are refused`() {
        listOf(
            "", "   ", "0917123456", "091712345678", "08171234567", "8171234567",
            "+6321234567", "+63917123456", "+6391712345678", "+14155550123", "+447911123456",
            "0917123456a", "++639171234567", "639", "+63"
        ).forEach { assertNull(it, SafetyContactRules.normalizePhone(it)) }
    }

    // ── Names ─────────────────────────────────────────────────────────────────

    @Test
    fun `a name is trimmed`() {
        assertEquals("Ana Cruz", SafetyContactRules.normalizeName("  Ana Cruz \n"))
    }

    @Test
    fun `a blank name or one over the maximum is refused`() {
        assertNull(SafetyContactRules.normalizeName(""))
        assertNull(SafetyContactRules.normalizeName("   "))
        assertNull(SafetyContactRules.normalizeName("a".repeat(SafetyContactRules.MAX_NAME_LENGTH + 1)))
        assertEquals(100, SafetyContactRules.normalizeName("a".repeat(100))?.length)
    }

    // ── Cap ───────────────────────────────────────────────────────────────────

    @Test
    fun `adding is allowed below three stored contacts and not at or above it`() {
        assertTrue(SafetyContactRules.canAdd(0))
        assertTrue(SafetyContactRules.canAdd(2))
        assertFalse(SafetyContactRules.canAdd(3))
        assertFalse(SafetyContactRules.canAdd(5))
    }

    @Test
    fun `a new contact is refused at the cap, before anything else is checked`() {
        val three = listOf(contact("a", "+639170000001"), contact("b", "+639170000002"), contact("c", "+639170000003"))
        assertEquals(Check.Refused(Problem.FULL), SafetyContactRules.check("", "x", three))
    }

    @Test
    fun `an edit is never refused for the count, even over the cap`() {
        val four = (1..4).map { contact("k$it", "+63917000000$it") }
        assertEquals(
            Check.Ok("Lola", "+639170000001"),
            SafetyContactRules.check("Lola", "09170000001", four, editingId = "k1")
        )
    }

    @Test
    fun `the cap counts stored contacts, texted or not`() {
        // Two stored, one of them from abroad and so not texted: a third may still be added...
        val two = listOf(contact("a", "+639170000001"), contact("b", "+14155550123"))
        assertTrue(SafetyContactRules.check("C", "09170000003", two) is Check.Ok)
        // ...but three stored is full even though only two are texted.
        val three = two + contact("c", "+639170000003")
        assertEquals(Check.Refused(Problem.FULL), SafetyContactRules.check("D", "09170000004", three))
    }

    // ── Duplicates ────────────────────────────────────────────────────────────

    @Test
    fun `a number already stored is a duplicate in any spelling`() {
        val stored = listOf(contact("a", "+639171234567"))
        assertEquals(Check.Refused(Problem.DUPLICATE), SafetyContactRules.check("B", "0917 123 4567", stored))
        assertEquals(Check.Refused(Problem.DUPLICATE), SafetyContactRules.check("B", "9171234567", stored))
    }

    @Test
    fun `an old record stored in another spelling still counts as a duplicate`() {
        val stored = listOf(contact("a", "09171234567"))
        assertTrue(SafetyContactRules.isDuplicate("+639171234567", stored))
    }

    @Test
    fun `editing a contact without changing its number is not a duplicate of itself`() {
        val stored = listOf(contact("a", "+639171234567"), contact("b", "+639179999999"))
        assertEquals(
            Check.Ok("Renamed", "+639171234567"),
            SafetyContactRules.check("Renamed", "09171234567", stored, editingId = "a")
        )
        assertEquals(
            Check.Refused(Problem.DUPLICATE),
            SafetyContactRules.check("Renamed", "09179999999", stored, editingId = "a")
        )
    }

    // ── The whole check ───────────────────────────────────────────────────────

    @Test
    fun `the check names the first problem it finds`() {
        assertEquals(Check.Refused(Problem.NAME_MISSING), SafetyContactRules.check("  ", "bad", emptyList()))
        assertEquals(
            Check.Refused(Problem.NAME_TOO_LONG),
            SafetyContactRules.check("x".repeat(101), "09171234567", emptyList())
        )
        assertEquals(Check.Refused(Problem.PHONE_INVALID), SafetyContactRules.check("Ana", "+14155550123", emptyList()))
    }

    @Test
    fun `a good contact comes back trimmed and normalised`() {
        assertEquals(
            Check.Ok("Ana Cruz", "+639171234567"),
            SafetyContactRules.check(" Ana Cruz ", "0917-123-4567", emptyList())
        )
    }

    @Test
    fun `the account's own number is refused, in any spelling`() {
        assertEquals(
            Check.Refused(Problem.OWN_NUMBER),
            SafetyContactRules.check("Me", "0917 123 4567", emptyList(), ownPhone = "+639171234567")
        )
        assertTrue(SafetyContactRules.check("Ana", "09171234568", emptyList(), ownPhone = "+639171234567") is Check.Ok)
        assertTrue(SafetyContactRules.check("Ana", "09171234567", emptyList(), ownPhone = null) is Check.Ok)
    }
}
