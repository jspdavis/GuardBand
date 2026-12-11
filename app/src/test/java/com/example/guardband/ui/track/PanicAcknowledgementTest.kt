package com.example.guardband.ui.track

import com.example.guardband.data.model.AlertStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PanicAcknowledgement], [BandMarkerIcon.RingStyle.of] and [acknowledgedOutline]: when a panic stops being red, and what amber looks like. */
class PanicAcknowledgementTest {

    @Test
    fun `no acknowledgement and no status is unanswered`() {
        assertFalse(PanicAcknowledgement.isAcknowledged(8, emptyMap(), emptyMap()))
    }

    @Test
    fun `any guardian's acknowledgement answers it`() {
        assertTrue(PanicAcknowledgement.isAcknowledged(8, mapOf(8L to mapOf("uid-g" to 1L)), emptyMap()))
    }

    @Test
    fun `an empty acknowledgement map for the panic does not`() {
        assertFalse(PanicAcknowledgement.isAcknowledged(8, mapOf(8L to emptyMap()), emptyMap()))
    }

    @Test
    fun `Acknowledged and Resolved statuses answer it, Active does not`() {
        assertTrue(PanicAcknowledgement.isAcknowledged(8, emptyMap(), mapOf(8L to AlertStatus.ACKNOWLEDGED)))
        assertTrue(PanicAcknowledgement.isAcknowledged(8, emptyMap(), mapOf(8L to AlertStatus.RESOLVED)))
        assertFalse(PanicAcknowledgement.isAcknowledged(8, emptyMap(), mapOf(8L to AlertStatus.ACTIVE)))
    }

    @Test
    fun `another panic's records say nothing about this one`() {
        assertFalse(
            PanicAcknowledgement.isAcknowledged(
                8,
                mapOf(7L to mapOf("uid-g" to 1L)),
                mapOf(7L to AlertStatus.RESOLVED)
            )
        )
    }

    @Test
    fun `each pin style has its ring`() {
        assertEquals(BandMarkerIcon.RingStyle.PANIC, BandMarkerIcon.RingStyle.of(PinStyle.PANIC))
        assertEquals(BandMarkerIcon.RingStyle.ACKNOWLEDGED, BandMarkerIcon.RingStyle.of(PinStyle.ACKNOWLEDGED))
        assertEquals(BandMarkerIcon.RingStyle.STALE, BandMarkerIcon.RingStyle.of(PinStyle.STALE))
        assertEquals(BandMarkerIcon.RingStyle.NORMAL, BandMarkerIcon.RingStyle.of(PinStyle.LIVE))
    }

    // ── The three-way answer (2026-12-11) ───────────────────────────────────

    @Test
    fun `nothing is unanswered`() {
        assertEquals(PanicAnswer.UNANSWERED, PanicAcknowledgement.answerOf(8, emptyMap(), emptyMap()))
        assertEquals(
            PanicAnswer.UNANSWERED,
            PanicAcknowledgement.answerOf(8, emptyMap(), mapOf(8L to AlertStatus.ACTIVE))
        )
    }

    @Test
    fun `a guardian's acknowledgement or an Acknowledged status is acknowledged`() {
        assertEquals(
            PanicAnswer.ACKNOWLEDGED,
            PanicAcknowledgement.answerOf(8, mapOf(8L to mapOf("uid-g" to 1L)), emptyMap())
        )
        assertEquals(
            PanicAnswer.ACKNOWLEDGED,
            PanicAcknowledgement.answerOf(8, emptyMap(), mapOf(8L to AlertStatus.ACKNOWLEDGED))
        )
        // An Active status someone acknowledged reads Acknowledged, as the chips do.
        assertEquals(
            PanicAnswer.ACKNOWLEDGED,
            PanicAcknowledgement.answerOf(8, mapOf(8L to mapOf("uid-g" to 1L)), mapOf(8L to AlertStatus.ACTIVE))
        )
    }

    @Test
    fun `Resolved wins over any acknowledgement`() {
        assertEquals(
            PanicAnswer.RESOLVED,
            PanicAcknowledgement.answerOf(8, mapOf(8L to mapOf("uid-g" to 1L)), mapOf(8L to AlertStatus.RESOLVED))
        )
    }

    // ── The amber ring's outline ─────────────────────────────────────────────

    @Test
    fun `the outline is the amber at 55 percent, opaque`() {
        // alert_low_battery, light and dark.
        assertEquals(0xFF875900.toInt(), acknowledgedOutline(0xFFF5A100.toInt()))
        assertEquals(0xFF8C6E30.toInt(), acknowledgedOutline(0xFFFFC857.toInt()))
    }
}
