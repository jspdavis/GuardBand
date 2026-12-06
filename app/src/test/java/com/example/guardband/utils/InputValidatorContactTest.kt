package com.example.guardband.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The contact name, relationship and count rules (D2). No Robolectric needed. */
class InputValidatorContactTest {

    // ── Name ──────────────────────────────────────────────────────────────────

    @Test
    fun `a normal name is accepted`() {
        assertTrue(InputValidator.isValidContactName("Jordan Lee"))
    }

    @Test
    fun `a blank name is rejected`() {
        assertFalse(InputValidator.isValidContactName(""))
        assertFalse(InputValidator.isValidContactName("   "))
    }

    @Test
    fun `a name is measured after trimming`() {
        val name = "a".repeat(InputValidator.MAX_CONTACT_NAME_LENGTH)

        assertTrue(InputValidator.isValidContactName("  $name  "))
    }

    @Test
    fun `a name at the limit is accepted and one over is rejected`() {
        assertTrue(
            InputValidator.isValidContactName("a".repeat(InputValidator.MAX_CONTACT_NAME_LENGTH))
        )
        assertFalse(
            InputValidator.isValidContactName("a".repeat(InputValidator.MAX_CONTACT_NAME_LENGTH + 1))
        )
    }

    // ── Relationship (optional) ───────────────────────────────────────────────

    @Test
    fun `a blank relationship is accepted because the field is optional`() {
        assertTrue(InputValidator.isValidContactRelationship(""))
        assertTrue(InputValidator.isValidContactRelationship("   "))
    }

    @Test
    fun `a relationship at the limit is accepted and one over is rejected`() {
        assertTrue(
            InputValidator.isValidContactRelationship(
                "a".repeat(InputValidator.MAX_RELATIONSHIP_LENGTH)
            )
        )
        assertFalse(
            InputValidator.isValidContactRelationship(
                "a".repeat(InputValidator.MAX_RELATIONSHIP_LENGTH + 1)
            )
        )
    }

    // ── Counts ────────────────────────────────────────────────────────────────

    @Test
    fun `adding is always allowed regardless of count`() {
        assertTrue(InputValidator.canAddContact(0))
        assertTrue(InputValidator.canAddContact(10))
        assertTrue(InputValidator.canAddContact(100))
    }
}
