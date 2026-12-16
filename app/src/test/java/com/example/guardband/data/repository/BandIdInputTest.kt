package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BandIdInputTest {

    @Test
    fun `an anonymous uid is a band id, case kept`() {
        val uid = "aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"

        assertEquals(uid, BandIdInput.deviceIdOf(uid))
    }

    @Test
    fun `the demo band's id is a band id`() {
        assertEquals("guardband-001", BandIdInput.deviceIdOf("guardband-001"))
    }

    @Test
    fun `spaces and line breaks around a pasted id are dropped`() {
        assertEquals("abcd1234", BandIdInput.deviceIdOf("  abcd1234\n"))
    }

    @Test
    fun `blank is not a band id`() {
        assertNull(BandIdInput.deviceIdOf("   "))
    }

    @Test
    fun `characters RTDB refuses in a key are refused here`() {
        listOf("ab.cd", "ab/cd", "ab#cd", "ab\$cd", "ab[cd]", "ab cd").forEach {
            assertNull(it, BandIdInput.deviceIdOf(it))
        }
    }

    @Test
    fun `too short or too long is not a band id`() {
        assertNull(BandIdInput.deviceIdOf("abc"))
        assertNull(BandIdInput.deviceIdOf("a".repeat(65)))
    }

    @Test
    fun `a pasted QR payload is read as its band id`() {
        assertEquals("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t", BandIdInput.deviceIdOf("GB:aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"))
    }

    @Test
    fun `a band's QR code gives its id, case kept`() {
        assertEquals("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t", BandIdInput.fromScan("GB:aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"))
        assertEquals("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t", BandIdInput.fromScan(" gb:aB3dE5fG7hI9jK1lM3nO5pQ7rS9t\n"))
    }

    @Test
    fun `a QR code without the band's prefix is not a band's`() {
        assertNull(BandIdInput.fromScan("aB3dE5fG7hI9jK1lM3nO5pQ7rS9t"))
        assertNull(BandIdInput.fromScan("hello"))
        assertNull(BandIdInput.fromScan("https://example.com/GB:abcd1234"))
    }

    @Test
    fun `a band's prefix with no usable id is refused`() {
        assertNull(BandIdInput.fromScan("GB:"))
        assertNull(BandIdInput.fromScan("GB:ab/cd1234"))
        assertNull(BandIdInput.fromScan("GB:abc"))
    }
}
