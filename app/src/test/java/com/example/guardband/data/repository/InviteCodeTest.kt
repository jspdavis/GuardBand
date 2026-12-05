package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/**
 * What an invite code may be. RTDBS-RULES.md checks the same pattern
 * (`^[A-Z2-9]{8}$`); a change here without one there makes every invite fail.
 */
class InviteCodeTest {

    @Test
    fun `eight characters from A-Z and 2-9`() {
        assertEquals(8, InviteCode.LENGTH)
        assertEquals("ABCD2345", InviteCode.normalize("ABCD2345"))
    }

    @Test
    fun `what people type is tidied up`() {
        assertEquals("ABCDEFGH", InviteCode.normalize("abcdefgh"))
        assertEquals("ABCDEFGH", InviteCode.normalize("  ABCD-EFGH \n"))
        assertEquals("ABCDEFGH", InviteCode.normalize("ABCD EFGH"))
    }

    @Test
    fun `the old six-character codes are refused`() {
        assertNull(InviteCode.normalize("ABC234"))
    }

    @Test
    fun `wrong lengths are refused`() {
        assertNull(InviteCode.normalize(""))
        assertNull(InviteCode.normalize("ABCDEFG"))
        assertNull(InviteCode.normalize("ABCDEFGHJ"))
    }

    @Test
    fun `0 and 1 are refused rather than guessed at`() {
        assertNull(InviteCode.normalize("ABCDEFG0"))
        assertNull(InviteCode.normalize("ABCDEFG1"))
    }

    @Test
    fun `anything else is refused`() {
        listOf("ABCDEFG!", "ABCDEFG_", "ABCDÉFGH", "ABCD/EFG", "ABCD.EFG").forEach {
            assertNull(it, InviteCode.normalize(it))
        }
    }

    @Test
    fun `generated codes always pass normalize unchanged`() {
        val random = SecureRandom()
        repeat(500) {
            val code = InviteCode.generate(random)
            assertEquals(code, InviteCode.normalize(code))
        }
    }

    @Test
    fun `generated codes use the whole alphabet and nothing else`() {
        val seen = mutableSetOf<Char>()
        val random = SecureRandom()
        repeat(2_000) { seen += InviteCode.generate(random).toSet() }

        assertEquals(InviteCode.ALPHABET.toSet(), seen)
        assertTrue('0' !in seen && '1' !in seen)
    }

    @Test
    fun `codes live 24 hours`() {
        assertEquals(24 * 60 * 60 * 1000L, InviteCode.TTL_MS)
    }
}
