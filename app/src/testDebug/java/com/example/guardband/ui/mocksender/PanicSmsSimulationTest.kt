package com.example.guardband.ui.mocksender

import com.example.guardband.ui.mocksender.BandContactsWire.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The simulated texts: full on screen, and **never** a full number, a name or
 * a coordinate on the Logcat path.
 */
class PanicSmsSimulationTest {

    private val recipients = listOf(
        Recipient("Maria Santos", "+639171234567"),
        Recipient("Jun Reyes", "+639281112222")
    )

    private val lat = 10.315712
    private val lng = 123.885403

    @Test
    fun `the screen shows each recipient's name, number and the full text`() {
        val result = PanicSmsSimulation.simulate(recipients, "Ana", lat, lng)

        assertEquals(2, result.screen.size)
        val first = result.screen[0]
        assertTrue(first.contains("Maria Santos"))
        assertTrue(first.contains("+639171234567"))
        assertTrue(first.contains(PanicSmsText.text("Ana", lat, lng)))
        assertTrue(first.contains("1 part"))
    }

    @Test
    fun `the log never holds a full number, a name or a coordinate`() {
        for ((wearer, la, ln) in listOf(Triple("Ana", lat, lng), Triple(null, -lat, -lng), Triple("Ana", null, null))) {
            val log = PanicSmsSimulation.simulate(recipients, wearer, la, ln).log
            assertEquals(2, log.size)

            val forbidden = listOf(
                "+639171234567", "639171234567", "9171234567", "+639281112222", "9281112222",
                "Maria", "Santos", "Jun", "Reyes", "Ana",
                "10.31571", "123.88540", "10.3157", "123.8854", "maps.google.com"
            )
            for (line in log) {
                for (secret in forbidden) assertFalse("log line holds $secret: $line", line.contains(secret))
                // No run of digits longer than the mask keeps, and no decimal number.
                assertFalse(line, Regex("[0-9]{6,}").containsMatchIn(line))
                assertFalse(line, Regex("[0-9]\\.[0-9]").containsMatchIn(line))
            }
        }
    }

    @Test
    fun `the log masks the number and uses the placeholders`() {
        val log = PanicSmsSimulation.simulate(recipients, "Ana", lat, lng).log

        assertEquals(
            "would send to +63917•••4567, 1 part, GSM-7, 104 units: " +
                "GuardBand alert: <wearer> pressed their panic button. Location: <location link>",
            log[0]
        )
        assertTrue(log[1].startsWith("would send to +63928•••2222"))
    }

    @Test
    fun `with no fix the log has the no-fix text, not a link placeholder`() {
        val log = PanicSmsSimulation.simulate(recipients, "Ana", null, null).log

        assertTrue(log[0].endsWith(PanicSmsText.NO_FIX))
        assertFalse(log[0].contains(PanicSmsSimulation.LOG_LINK))
    }

    @Test
    fun `with nobody in the copy nothing would be sent, and the log says so`() {
        val result = PanicSmsSimulation.simulate(emptyList(), "Ana", lat, lng)

        assertTrue(result.screen.isEmpty())
        assertEquals(listOf("panic: no recipients in the band's copy, nothing would be sent"), result.log)
    }

    @Test
    fun `a short or odd number is masked whole`() {
        assertEquals("+63917•••4567", PanicSmsSimulation.mask("+639171234567"))
        assertEquals("•••", PanicSmsSimulation.mask("12345"))
    }

    /** The tracking link holds the share token, a credential: on screen, never in the log. */
    @Test
    fun `the log never holds the tracking link`() {
        val live = "https://guardband-aae65.web.app/live#AbCdEfGhIjKlMnOpQrSt_-"
        val result = PanicSmsSimulation.simulate(recipients, "Ana", lat, lng, live)
        assertTrue(result.screen[0].contains(live))
        for (line in result.log) {
            assertFalse(line, line.contains("AbCdEfGhIjKlMnOpQrSt_-"))
            assertFalse(line, line.contains("guardband-aae65"))
            assertTrue(line, line.contains(PanicSmsSimulation.LOG_LIVE_LINK))
        }
    }
}
