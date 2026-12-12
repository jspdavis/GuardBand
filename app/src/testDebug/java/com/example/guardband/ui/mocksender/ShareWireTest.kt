package com.example.guardband.ui.mocksender

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * The live page's three bodies, which docs/web-share.md gives the firmware
 * and RTDBS-RULES.md checks (the emulator suite writes the same shapes).
 */
class ShareWireTest {

    private val ts = """{".sv":"timestamp"}"""

    @Test
    fun `the panic writes the whole node`() {
        assertEquals(
            "{\"schemaVersion\":\"1.0\",\"status\":\"ACTIVE\",\"name\":\"Ana\"," +
                "\"startedAt\":$ts,\"updatedAt\":$ts," +
                "\"lat\":10.315700,\"lng\":123.885400,\"accuracyMeters\":8.0,\"locatedAt\":$ts," +
                "\"battery\":80,\"sequenceId\":61,\"trail\":{\"1\":{\"lat\":10.315700,\"lng\":123.885400,\"t\":$ts}}}",
            ShareWire.start("Ana", 10.3157, 123.8854, 8.0, 80, 61)
        )
    }

    @Test
    fun `no name on the band means no name field`() {
        assertFalse(ShareWire.start(null, 10.0, 123.0, 5.0, 50, 1).contains("\"name\""))
        assertFalse(ShareWire.start("   ", 10.0, 123.0, 5.0, 50, 1).contains("\"name\""))
    }

    @Test
    fun `the name is the first name, at most 40 characters`() {
        assertTrue(ShareWire.start("Ana Maria", 10.0, 123.0, 5.0, 50, 1).contains("\"name\":\"Ana\""))
        val long = "a".repeat(45)
        assertTrue(ShareWire.start(long, 10.0, 123.0, 5.0, 50, 1).contains("\"name\":\"${"a".repeat(40)}\""))
    }

    @Test
    fun `a name is escaped as JSON`() {
        assertEquals("\"A\\\"n\\\\a\"", ShareWire.quote("A\"n\\a"))
        assertEquals("\"a\\u000ab\"", ShareWire.quote("a\nb"))
    }

    @Test
    fun `no accuracy means no accuracy field`() {
        assertFalse(ShareWire.start("Ana", 10.0, 123.0, null, 50, 1).contains("accuracyMeters"))
    }

    @Test
    fun `a tracking update is a multi-path patch with its trail slot`() {
        assertEquals(
            "{\"updatedAt\":$ts,\"lat\":10.316000,\"lng\":123.886000,\"accuracyMeters\":6.0,\"locatedAt\":$ts," +
                "\"trail/2\":{\"lat\":10.316000,\"lng\":123.886000,\"t\":$ts},\"battery\":79,\"sequenceId\":62}",
            ShareWire.update(10.316, 123.886, 6.0, 79, 62)
        )
    }

    @Test
    fun `an update with no fix moves only the battery and the sequence`() {
        assertEquals(
            "{\"updatedAt\":$ts,\"battery\":78,\"sequenceId\":63}",
            ShareWire.update(null, null, null, 78, 63)
        )
    }

    @Test
    fun `the end removes every position field`() {
        assertEquals(
            "{\"status\":\"ENDED\",\"endedAt\":$ts,\"updatedAt\":$ts," +
                "\"lat\":null,\"lng\":null,\"accuracyMeters\":null,\"locatedAt\":null,\"trail\":null}",
            ShareWire.end()
        )
    }

    @Test
    fun `the trail is a ring of 60 slots`() {
        assertEquals(0, ShareWire.slot(0))
        assertEquals(59, ShareWire.slot(59))
        assertEquals(0, ShareWire.slot(60))
        assertEquals(1, ShareWire.slot(121))
    }

    @Test
    fun `the battery is kept within 0 to 100`() {
        assertTrue(ShareWire.update(null, null, null, 140, 1).contains("\"battery\":100"))
        assertTrue(ShareWire.update(null, null, null, -5, 1).contains("\"battery\":0"))
    }

    /** A comma decimal would be invalid JSON. */
    @Test
    fun `coordinates use a dot whatever the locale`() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertTrue(ShareWire.update(10.5, 123.25, 4.5, 50, 1).contains("\"lat\":10.500000,\"lng\":123.250000,\"accuracyMeters\":4.5"))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
