package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64

/** The share token's shape, which RTDBS-RULES.md checks too (`^[A-Za-z0-9_-]{22}$`). */
class ShareTokenTest {

    @Test
    fun `a new token is 22 base64url characters`() {
        repeat(200) {
            val token = ShareToken.generate()
            assertEquals(ShareToken.LENGTH, token.length)
            assertTrue(token, Regex("^[A-Za-z0-9_-]{22}$").matches(token))
            assertTrue(ShareToken.isValid(token))
        }
    }

    @Test
    fun `two tokens differ`() {
        val seen = HashSet<String>()
        repeat(1000) { assertTrue(seen.add(ShareToken.generate())) }
    }

    /** The encoder against the JDK's (the app cannot use java.util.Base64: minSdk 24). */
    @Test
    fun `the encoding matches RFC 4648 base64url without padding`() {
        val random = SecureRandom()
        val jdk = Base64.getUrlEncoder().withoutPadding()
        for (size in 0..40) {
            val bytes = ByteArray(size).also { random.nextBytes(it) }
            assertEquals("size $size", jdk.encodeToString(bytes), ShareToken.encode(bytes))
        }
    }

    @Test
    fun `every byte value encodes`() {
        val all = ByteArray(256) { it.toByte() }
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(all), ShareToken.encode(all))
    }

    /** 16 bytes from the source it is given, encoded; nothing else goes in. */
    @Test
    fun `a token is the encoding of 16 bytes from the random source it is given`() {
        val fixed = object : SecureRandom() {
            override fun nextBytes(bytes: ByteArray) {
                for (i in bytes.indices) bytes[i] = (i * 17 + 3).toByte()
            }
        }
        val expected = ShareToken.encode(ByteArray(ShareToken.BYTES) { (it * 17 + 3).toByte() })
        assertEquals(expected, ShareToken.generate(fixed))
        assertNotEquals(expected, ShareToken.generate())
    }

    @Test
    fun `only a token's shape is valid`() {
        assertTrue(ShareToken.isValid("AbCdEfGhIjKlMnOpQrSt_-"))
        assertFalse(ShareToken.isValid(null))
        assertFalse(ShareToken.isValid(""))
        assertFalse(ShareToken.isValid("AbCdEfGhIjKlMnOpQrSt_"))
        assertFalse(ShareToken.isValid("AbCdEfGhIjKlMnOpQrSt_-x"))
        assertFalse(ShareToken.isValid("AbCdEfGhIjKlMnOpQrSt+/"))
        assertFalse(ShareToken.isValid("AbCdEfGhIjKlMnOpQrSt=="))
        assertFalse(ShareToken.isValid(1234))
    }

    @Test
    fun `the path is the band's shareToken node`() {
        assertEquals("devices/bandA/shareToken", ShareToken.path("bandA"))
    }
}
