package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.track.SignalStubTimer.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The signal stub's 12 seconds (2026-12-12): what starts them, what keeps them, what brings them back. */
class SignalStubTimerTest {

    private val showMs = SignalStubTimer.SHOW_MS

    private fun latest(seq: Long, type: AlertType = AlertType.CHECKIN) = TrackSignal.Latest(
        Alert(
            schemaVersion = "1.0",
            deviceId = "band-cam",
            type = type.name,
            timestamp = "2026-12-12T08:12:00Z",
            sequenceId = seq
        ),
        elapsed = null
    )

    private fun key(seq: Long, band: String = "band-cam", answer: PanicAnswer? = null) =
        SignalStubTimer.keyOf(latest(seq), band, answer)

    @Test
    fun `a message shows for its time, then hides`() {
        val timer = SignalStubTimer()
        assertEquals(Decision.Show(showMs), timer.decide(key(1), now = 1_000))
        assertEquals(Decision.Show(2_000), timer.decide(key(1), now = 1_000 + showMs - 2_000))
        assertEquals(Decision.Hide, timer.decide(key(1), now = 1_000 + showMs))
    }

    @Test
    fun `the same message again does not restart its time`() {
        val timer = SignalStubTimer()
        timer.decide(key(1), now = 0)
        timer.decide(key(1), now = 5_000)
        assertEquals(Decision.Hide, timer.decide(key(1), now = showMs + 1))
    }

    @Test
    fun `a newer message shows it again`() {
        val timer = SignalStubTimer()
        timer.decide(key(1), now = 0)
        assertEquals(Decision.Hide, timer.decide(key(1), now = showMs))
        assertEquals(Decision.Show(showMs), timer.decide(key(2), now = showMs + 100))
    }

    @Test
    fun `a panic acknowledged or resolved shows it again`() {
        val timer = SignalStubTimer()
        timer.decide(key(4), now = 0)
        timer.decide(key(4), now = showMs)
        assertEquals(Decision.Show(showMs), timer.decide(key(4, answer = PanicAnswer.ACKNOWLEDGED), now = showMs + 1))
        assertNotEquals(key(4, answer = PanicAnswer.ACKNOWLEDGED), key(4, answer = PanicAnswer.RESOLVED))
    }

    @Test
    fun `another band shows it again`() {
        val timer = SignalStubTimer()
        timer.decide(key(1, band = "band-cam"), now = 0)
        timer.decide(key(1, band = "band-cam"), now = showMs)
        assertEquals(Decision.Show(showMs), timer.decide(key(1, band = "band-me"), now = showMs + 1))
    }

    @Test
    fun `a reset shows the same message again, for its full time`() {
        val timer = SignalStubTimer()
        timer.decide(key(1), now = 0)
        assertEquals(Decision.Hide, timer.decide(key(1), now = showMs))
        timer.reset()
        assertEquals(Decision.Show(showMs), timer.decide(key(1), now = showMs + 50))
    }

    @Test
    fun `loading, a failed read and Join Circle always show`() {
        for (signal in listOf(TrackSignal.Loading, TrackSignal.Unavailable, TrackSignal.NoBand)) {
            assertNull(signal.toString(), SignalStubTimer.keyOf(signal, "band-cam", null))
        }
        val timer = SignalStubTimer()
        assertEquals(Decision.Show(null), timer.decide(null, now = 0))
        assertEquals(Decision.Show(null), timer.decide(null, now = 10 * showMs))
    }

    @Test
    fun `nothing recent hides too, and a first message after loading starts its own time`() {
        val timer = SignalStubTimer()
        val none = SignalStubTimer.keyOf(TrackSignal.None, "band-cam", null)
        timer.decide(none, now = 0)
        assertEquals(Decision.Hide, timer.decide(none, now = showMs))

        timer.decide(null, now = showMs + 10) // loading again
        assertEquals(Decision.Show(showMs), timer.decide(key(3), now = showMs + 20))
    }
}
