package com.example.guardband.ui.mocksender

import com.example.guardband.ui.mocksender.PanicSmsText.Encoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** The panic text, exactly as approved (the firmware's spec), and its SMS size. */
class PanicSmsTextTest {

    @Test
    fun `with a fix it is the approved text, with a 5-decimal map link`() {
        assertEquals(
            "GuardBand alert: Ana pressed their panic button. Location: https://maps.google.com/?q=10.31570,123.88540",
            PanicSmsText.text("Ana", 10.3157, 123.8854)
        )
    }

    @Test
    fun `without a fix it says so instead of a broken link`() {
        val expected = "GuardBand alert: Ana pressed their panic button. Location unavailable (no GPS fix)."
        assertEquals(expected, PanicSmsText.text("Ana", null, null))
        assertEquals(expected, PanicSmsText.text("Ana", 10.3, null))
        assertEquals(expected, PanicSmsText.text("Ana", Double.NaN, 123.8))
        assertEquals(expected, PanicSmsText.text("Ana", 91.0, 123.8))
    }

    @Test
    fun `no name uses the fallback`() {
        val expected = "GuardBand alert: the wearer of this GuardBand pressed their panic button. " +
            "Location unavailable (no GPS fix)."
        assertEquals(expected, PanicSmsText.text(null, null, null))
        assertEquals(expected, PanicSmsText.text("   ", null, null))
    }

    @Test
    fun `the name is a first name of at most 40 characters`() {
        assertEquals("Ana", PanicSmsText.nameOf(" Ana Maria Cruz "))
        assertEquals("a".repeat(40), PanicSmsText.nameOf("a".repeat(55)))
    }

    @Test
    fun `coordinates always use a dot, round to 5 decimals and keep their sign`() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(
                "https://maps.google.com/?q=-33.86882,151.20930",
                PanicSmsText.locationLink(-33.868819, 151.2093)
            )
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun `a missing or impossible point has no link`() {
        assertNull(PanicSmsText.locationLink(null, 1.0))
        assertNull(PanicSmsText.locationLink(1.0, Double.POSITIVE_INFINITY))
        assertNull(PanicSmsText.locationLink(1.0, 181.0))
    }

    // ── Size ──────────────────────────────────────────────────────────────────

    @Test
    fun `the approved text fits one GSM-7 part, with the fallback name too`() {
        val withName = PanicSmsText.measure(PanicSmsText.text("Ana", 10.3157, 123.8854))
        assertEquals(PanicSmsText.Size(Encoding.GSM_7, 104, 1), withName)

        val fallback = PanicSmsText.measure(PanicSmsText.text(null, -10.31571, -123.88541))
        assertEquals(Encoding.GSM_7, fallback.encoding)
        assertEquals(1, fallback.parts)
    }

    @Test
    fun `a 40-character name with a negative link is the longest, still one part`() {
        val size = PanicSmsText.measure(PanicSmsText.text("a".repeat(40), -89.99999, -179.99999))
        assertEquals(1, size.parts)
    }

    @Test
    fun `a name outside the GSM alphabet makes it UCS-2, and two parts`() {
        val size = PanicSmsText.measure(PanicSmsText.text("Ana😀", 10.3157, 123.8854))
        assertEquals(Encoding.UCS_2, size.encoding)
        assertEquals(2, size.parts)
    }

    @Test
    fun `accented Latin names in the GSM alphabet stay GSM-7`() {
        assertEquals(Encoding.GSM_7, PanicSmsText.measure(PanicSmsText.text("José", 1.0, 1.0)).encoding)
        assertEquals(Encoding.GSM_7, PanicSmsText.measure(PanicSmsText.text("Ñoño", 1.0, 1.0)).encoding)
    }

    @Test
    fun `part boundaries follow GSM 03_38`() {
        assertEquals(PanicSmsText.Size(Encoding.GSM_7, 160, 1), PanicSmsText.measure("a".repeat(160)))
        assertEquals(PanicSmsText.Size(Encoding.GSM_7, 161, 2), PanicSmsText.measure("a".repeat(161)))
        assertEquals(PanicSmsText.Size(Encoding.GSM_7, 307, 3), PanicSmsText.measure("a".repeat(307)))
        // An extension character takes two septets.
        assertEquals(PanicSmsText.Size(Encoding.GSM_7, 161, 2), PanicSmsText.measure("a".repeat(159) + "€"))
        assertEquals(PanicSmsText.Size(Encoding.UCS_2, 70, 1), PanicSmsText.measure("ж".repeat(70)))
        assertEquals(PanicSmsText.Size(Encoding.UCS_2, 71, 2), PanicSmsText.measure("ж".repeat(71)))
    }

    // ── With the band's tracking link (feature/web-share, option B) ─────────

    private val live = "https://guardband-aae65.web.app/live#AbCdEfGhIjKlMnOpQrSt_-"

    @Test
    fun `with a tracking link the text gives the live page, then the map`() {
        assertEquals(
            "GuardBand alert: Ana pressed their panic button. Live location: $live " +
                "Map: https://maps.google.com/?q=10.31570,123.88540",
            PanicSmsText.text("Ana", 10.3157, 123.8854, live)
        )
    }

    @Test
    fun `with a tracking link and no fix the text says so after the link`() {
        assertEquals(
            "GuardBand alert: Ana pressed their panic button. Live location: $live Location unavailable (no GPS fix).",
            PanicSmsText.text("Ana", null, null, live)
        )
    }

    /** Option B was chosen knowing it is two parts: phones show them joined. */
    @Test
    fun `the text with both links is two GSM-7 parts`() {
        val size = PanicSmsText.measure(PanicSmsText.text("Ana", 10.3157, 123.8854, live))
        assertEquals(Encoding.GSM_7, size.encoding)
        assertEquals(2, size.parts)
        val longest = PanicSmsText.measure(PanicSmsText.text("a".repeat(40), -89.99999, -179.99999, live))
        assertEquals(2, longest.parts)
    }

    @Test
    fun `a band with no token sends the text it always did`() {
        assertEquals(PanicSmsText.text("Ana", 10.3157, 123.8854), PanicSmsText.text("Ana", 10.3157, 123.8854, null))
    }
}
