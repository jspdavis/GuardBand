package com.example.guardband.ui.home

import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.ui.notifications.PanicKey
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.PanicAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every rule of [PanicAutoNav]: which read of a band's newest panic takes the host to Track. */
class PanicAutoNavTest {

    private val now = BandStatus.parseIsoUtcMillis("2026-12-12T10:00:00Z")!!
    private val band = "band-ana"

    private fun panic(seq: Long, timestamp: String = "2026-12-12T09:59:30Z") =
        FakeAlertRepository.alert(seq, "PANIC", timestamp = timestamp, deviceId = band)

    private fun decide(
        newest: com.example.guardband.data.model.Alert?,
        firstRead: Boolean = false,
        baseline: Long? = null,
        handled: Boolean = false
    ) = PanicAutoNav.decide(band, newest, firstRead, baseline, handled, now)

    @Test
    fun `a band with no panic is never a candidate`() {
        assertEquals(PanicAutoNav.Decision(baseline = null), decide(null, firstRead = true))
        assertEquals(PanicAutoNav.Decision(baseline = 4), decide(null, baseline = 4))
    }

    @Test
    fun `a newer panic after the first read is a live candidate`() {
        val decision = decide(panic(5), baseline = 4)

        assertEquals(PanicKey(band, 5), decision.candidate)
        assertFalse(decision.onOpen)
        assertEquals(5L, decision.baseline)
    }

    @Test
    fun `the first panic ever, after a first read with none, is a live candidate`() {
        assertEquals(PanicKey(band, 1), decide(panic(1), baseline = null).candidate)
    }

    @Test
    fun `the same panic read again is not a candidate`() {
        val decision = decide(panic(5), baseline = 5)

        assertNull(decision.candidate)
        assertEquals(5L, decision.baseline)
    }

    @Test
    fun `a handled panic is never a candidate, but still moves the baseline`() {
        val decision = decide(panic(6), baseline = 5, handled = true)

        assertNull(decision.candidate)
        assertEquals(6L, decision.baseline)
    }

    @Test
    fun `the first read jumps for a panic under five minutes old`() {
        val decision = decide(panic(5, "2026-12-12T09:56:00Z"), firstRead = true)

        assertEquals(PanicKey(band, 5), decision.candidate)
        assertTrue(decision.onOpen)
    }

    @Test
    fun `the first read never jumps for an older panic`() {
        val decision = decide(panic(5, "2026-12-12T09:54:59Z"), firstRead = true)

        assertNull(decision.candidate)
        assertEquals(5L, decision.baseline)
    }

    @Test
    fun `the first read never jumps for a panic with an unreadable time`() {
        assertNull(decide(panic(5, "yesterday"), firstRead = true).candidate)
    }

    @Test
    fun `a panic stamped in the future counts as fresh`() {
        assertEquals(PanicKey(band, 5), decide(panic(5, "2026-12-12T10:02:00Z"), firstRead = true).candidate)
    }

    @Test
    fun `a newly read panic over thirty minutes old is not followed`() {
        assertNull(decide(panic(5, "2026-12-12T09:29:59Z"), baseline = 4).candidate)
    }

    @Test
    fun `a newly read panic with an unreadable time is followed`() {
        assertEquals(PanicKey(band, 5), decide(panic(5, "yesterday"), baseline = 4).candidate)
    }

    @Test
    fun `a lower number than the baseline is a restarted history, read by its age`() {
        val fresh = decide(panic(2), baseline = 40)
        assertEquals(PanicKey(band, 2), fresh.candidate)
        assertTrue(fresh.onOpen)
        assertEquals(2L, fresh.baseline)

        assertNull(decide(panic(2, "2026-12-12T09:00:00Z"), baseline = 40).candidate)
    }

    @Test
    fun `only an unanswered panic jumps, and an unknown answer only for a live arrival`() {
        assertTrue(PanicAutoNav.shouldJump(PanicAnswer.UNANSWERED, onOpen = false))
        assertTrue(PanicAutoNav.shouldJump(PanicAnswer.UNANSWERED, onOpen = true))
        assertFalse(PanicAutoNav.shouldJump(PanicAnswer.ACKNOWLEDGED, onOpen = false))
        assertFalse(PanicAutoNav.shouldJump(PanicAnswer.RESOLVED, onOpen = false))
        assertTrue(PanicAutoNav.shouldJump(null, onOpen = false))
        assertFalse(PanicAutoNav.shouldJump(null, onOpen = true))
    }
}
