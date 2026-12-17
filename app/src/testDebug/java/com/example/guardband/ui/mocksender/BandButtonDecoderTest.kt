package com.example.guardband.ui.mocksender

import com.example.guardband.ui.mocksender.BandButtonDecoder.Gesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Mock Sender's band button, decoded with the firmware's rules: hold
 * 1.5 s for a panic (fired while held), two taps within 2 s for a check-in,
 * and during a panic two taps to cancel it while a hold does nothing.
 *
 * In `testDebug` because the decoder is debug-only code, like the Mock
 * Sender itself. Times are plain numbers: nothing waits.
 */
class BandButtonDecoderTest {

    private val decoder = BandButtonDecoder()

    /** A full tap from [at], let go [lengthMs] later, with a panic running or not at the release. */
    private fun press(at: Long, lengthMs: Long = 100, panic: Boolean = false): Gesture? {
        decoder.down(at)
        return decoder.up(at + lengthMs, panic)
    }

    // ── Panic ─────────────────────────────────────────────────────────────────

    @Test
    fun `the hold is timed for 1_5 s, and fires a panic while still held`() {
        assertEquals(1_500L, decoder.down(0))

        assertEquals(Gesture.PANIC, decoder.holdReached(1_500, panicRunning = false))
        // Letting go afterwards sends nothing more, and is not a first tap.
        assertNull(decoder.up(4_000, panicRunning = true))
        assertNull(decoder.windowLapsed(7_000))
    }

    @Test
    fun `a timer that fires early, or twice, sends one panic`() {
        decoder.down(0)

        assertNull(decoder.holdReached(1_499, panicRunning = false))
        assertEquals(Gesture.PANIC, decoder.holdReached(1_500, panicRunning = false))
        assertNull(decoder.holdReached(1_600, panicRunning = true))
    }

    @Test
    fun `letting go before 1_5 s is a tap, not a panic`() {
        decoder.down(0)

        assertEquals(Gesture.FIRST_PRESS, decoder.up(1_499, panicRunning = false))
        assertNull(decoder.holdReached(1_500, panicRunning = false))
    }

    // ── Check-in ──────────────────────────────────────────────────────────────

    @Test
    fun `two taps within 2 s are a check-in`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))
        assertEquals(Gesture.CHECK_IN, press(at = 1_900))
        assertNull(decoder.windowLapsed(2_200))
    }

    @Test
    fun `a second tap after 2 s starts again instead`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))
        assertEquals(Gesture.SINGLE_PRESS, decoder.windowLapsed(2_100))
        assertEquals(Gesture.FIRST_PRESS, press(at = 2_500))
    }

    @Test
    fun `a tap too late for the window, with its timer late too, is a new first tap`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))
        assertEquals(Gesture.FIRST_PRESS, press(at = 2_200))
    }

    @Test
    fun `three quick taps are one check-in and a new first tap`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))
        assertEquals(Gesture.CHECK_IN, press(at = 400))
        assertEquals(Gesture.FIRST_PRESS, press(at = 800))
    }

    @Test
    fun `a single tap sends nothing once its window is over`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))

        assertNull(decoder.windowLapsed(1_000))
        assertEquals(Gesture.SINGLE_PRESS, decoder.windowLapsed(2_100))
        assertNull(decoder.windowLapsed(2_200))
    }

    @Test
    fun `a panic between two taps leaves no check-in pending`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0))
        decoder.down(300)
        assertEquals(Gesture.PANIC, decoder.holdReached(1_800, panicRunning = false))
        assertNull(decoder.up(2_000, panicRunning = true))

        assertEquals(Gesture.FIRST_PRESS, press(at = 2_100, panic = true))
    }

    // ── During a panic ────────────────────────────────────────────────────────

    @Test
    fun `during a panic two taps cancel it, and are not a check-in`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0, panic = true))
        assertEquals(Gesture.CANCEL_PANIC, press(at = 500, panic = true))
        assertNull(decoder.windowLapsed(3_000))
    }

    @Test
    fun `whether it cancels is asked at the second tap`() {
        // The first tap came before the panic was pressed, the second during it.
        assertEquals(Gesture.FIRST_PRESS, press(at = 0, panic = false))
        assertEquals(Gesture.CANCEL_PANIC, press(at = 500, panic = true))
    }

    @Test
    fun `during a panic a hold sends nothing, and its release is not a tap`() {
        decoder.down(0)

        assertEquals(Gesture.HOLD_DURING_PANIC, decoder.holdReached(1_500, panicRunning = true))
        assertNull(decoder.up(5_000, panicRunning = true))
        assertNull(decoder.holdReached(5_000, panicRunning = true))
        // A tap after it is a first tap, not the second of a pair.
        assertEquals(Gesture.FIRST_PRESS, press(at = 5_200, panic = true))
    }

    @Test
    fun `a hold seen only at its release is not a tap`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0, panic = true))
        decoder.down(300)
        assertNull(decoder.up(2_000, panicRunning = true))
        assertNull(decoder.windowLapsed(5_000))
    }

    @Test
    fun `a third tap right after a cancel is a new first tap`() {
        assertEquals(Gesture.FIRST_PRESS, press(at = 0, panic = true))
        assertEquals(Gesture.CANCEL_PANIC, press(at = 400, panic = true))
        assertEquals(Gesture.FIRST_PRESS, press(at = 800, panic = false))
        assertEquals(Gesture.SINGLE_PRESS, decoder.windowLapsed(2_900))
    }

    // ── Cancelled touches ─────────────────────────────────────────────────────

    @Test
    fun `a touch the system cancels sends nothing`() {
        decoder.down(0)
        decoder.cancel()

        assertNull(decoder.holdReached(1_500, panicRunning = false))
        assertNull(decoder.up(1_600, panicRunning = false))
    }

    @Test
    fun `the timings are the firmware's`() {
        assertEquals(1_500L, BandButtonDecoder.PANIC_HOLD_MS)
        assertEquals(2_000L, BandButtonDecoder.DOUBLE_PRESS_MS)
    }
}
