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
    fun `entry takes either case, with or without the hyphen, and ignores spaces`() {
        for (typed in listOf("abcd-2345", "ABCD2345", "abcd 2345", " a b c d - 2 3 4 5 ", "AbCd-2345")) {
            assertEquals(typed, "ABCD2345", InviteCode.normalize(typed))
        }
    }

    @Test
    fun `it is shown as XXXX-XXXX everywhere`() {
        assertEquals("ABCD-2345", InviteCode.display("ABCD2345"))
        // Not a code: shown as it is rather than cut in two.
        assertEquals("ABC", InviteCode.display("ABC"))
    }

    @Test
    fun `the join field puts the hyphen in as the fifth character is typed`() {
        assertEquals("", InviteCode.asTyped(""))
        assertEquals("A", InviteCode.asTyped("a"))
        assertEquals("ABCD", InviteCode.asTyped("abcd"))
        assertEquals("ABCD-2", InviteCode.asTyped("abcd2"))
        assertEquals("ABCD-2345", InviteCode.asTyped("abcd2345"))
        // Typed with the hyphen, or pasted with spaces: the same.
        assertEquals("ABCD-2345", InviteCode.asTyped("ABCD-2345"))
        assertEquals("ABCD-2345", InviteCode.asTyped(" abcd 2345 "))
        // Backspacing over the hyphen leaves the first half.
        assertEquals("ABCD", InviteCode.asTyped("ABCD-"))
        // Nothing past eight, and no stray symbols.
        assertEquals("ABCD-2345", InviteCode.asTyped("abcd2345xyz"))
        assertEquals("ABCD-2345", InviteCode.asTyped("ab.cd_23/45"))
        // A 0 or 1 stays, so Join can say the code is wrong.
        assertEquals("ABC0-1234", InviteCode.asTyped("abc01234"))
        assertNull(InviteCode.normalize(InviteCode.asTyped("abc01234")))
    }

    @Test
    fun `what the field shows is always a code Join accepts once complete`() {
        val code = InviteCode.generate()
        assertEquals(code, InviteCode.normalize(InviteCode.asTyped(code.lowercase())))
        assertEquals(InviteCode.display(code), InviteCode.asTyped(code))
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
