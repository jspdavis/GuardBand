package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.PanicRecords
import com.example.guardband.data.model.StatusRecord
import com.example.guardband.ui.notifications.GuardianTier.PRIMARY
import com.example.guardband.ui.notifications.GuardianTier.SUPPORTING
import com.example.guardband.ui.notifications.PanicAlertLevel.ALARM
import com.example.guardband.ui.notifications.PanicAlertLevel.ENDED
import com.example.guardband.ui.notifications.PanicAlertLevel.HANDLED
import com.example.guardband.ui.notifications.PanicAlertLevel.PENDING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The panic alarm's rule (Batch C1): the whole table, then the rows that
 * matter most by name.
 */
class PanicAlertDeciderTest {

    private val window = PanicAlertDecider.WINDOW_MS
    private fun decide(facts: PanicAlertFacts) = PanicAlertDecider.decide(facts)

    // ── The whole table ──────────────────────────────────────────────────────

    /**
     * Every tier, every combination of the six flags, at four ages: just
     * sent, in the window, one millisecond before its end, at its end and
     * after, and a band clock running ahead. 2 x 64 x 6 = 768 rows, each
     * checked against the rule written out as a table.
     */
    @Test
    fun `the whole table`() {
        val ages = listOf(-60_000L, 0L, 10 * 60_000L, window - 1, window, window + 60 * 60_000L)
        var rows = 0
        for (tier in GuardianTier.entries) for (bits in 0 until 64) for (age in ages) {
            val facts = PanicAlertFacts(
                tier = tier,
                ownAck = bits and 1 != 0,
                anyPrimaryAck = bits and 2 != 0,
                anyAck = bits and 4 != 0,
                opened = bits and 8 != 0,
                resolvedByRightPerson = bits and 16 != 0,
                cancelledOnBand = bits and 32 != 0,
                panicAgeMs = age
            )
            val expected = when {
                age >= window -> ENDED
                facts.cancelledOnBand -> HANDLED
                tier == PRIMARY && !(facts.ownAck || facts.anyPrimaryAck || facts.opened || facts.resolvedByRightPerson) -> ALARM
                tier == PRIMARY -> HANDLED
                facts.ownAck || facts.anyAck || facts.opened || facts.resolvedByRightPerson -> HANDLED
                else -> PENDING
            }
            assertEquals("$facts", expected, decide(facts))
            rows++
        }
        assertEquals(768, rows)
    }

    // ── The rows that matter, by name ────────────────────────────────────────

    @Test
    fun `a primary guardian rings until something stops it`() {
        assertEquals(ALARM, decide(PanicAlertFacts(PRIMARY)))
        assertEquals(HANDLED, decide(PanicAlertFacts(PRIMARY, ownAck = true, anyPrimaryAck = true, anyAck = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(PRIMARY, anyPrimaryAck = true, anyAck = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(PRIMARY, opened = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(PRIMARY, resolvedByRightPerson = true)))
    }

    @Test
    fun `a supporting guardian's acknowledgement does not stop a primary guardian's alarm`() {
        assertEquals(ALARM, decide(PanicAlertFacts(PRIMARY, anyAck = true)))
    }

    @Test
    fun `a supporting guardian never rings, and is pending until anyone is on it`() {
        assertEquals(PENDING, decide(PanicAlertFacts(SUPPORTING)))
        assertEquals(HANDLED, decide(PanicAlertFacts(SUPPORTING, anyAck = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(SUPPORTING, ownAck = true, anyAck = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(SUPPORTING, opened = true)))
        assertEquals(HANDLED, decide(PanicAlertFacts(SUPPORTING, resolvedByRightPerson = true)))
    }

    @Test
    fun `nothing rings or waits after 30 minutes, and a band clock running ahead counts as just now`() {
        assertEquals(ENDED, decide(PanicAlertFacts(PRIMARY, panicAgeMs = window)))
        assertEquals(ENDED, decide(PanicAlertFacts(SUPPORTING, panicAgeMs = window)))
        assertEquals(ALARM, decide(PanicAlertFacts(PRIMARY, panicAgeMs = window - 1)))
        assertEquals(ALARM, decide(PanicAlertFacts(PRIMARY, panicAgeMs = -5 * 60_000L)))
    }

    // ── Who resolved it ──────────────────────────────────────────────────────

    private val owner = "uid-w"
    private val primaries = setOf("uid-p1", "uid-p2")

    @Test
    fun `a Resolved ends the alarm when the wearer or a current primary guardian set it`() {
        assertTrue(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.RESOLVED, owner), owner, primaries))
        assertTrue(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.RESOLVED, "uid-p2"), owner, primaries))
    }

    @Test
    fun `a Resolved with no by never ends the alarm`() {
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.RESOLVED, null), owner, primaries))
    }

    @Test
    fun `a Resolved from someone who is no longer primary does not end it`() {
        // uid-p3 was primary when it resolved; it is not one now.
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.RESOLVED, "uid-p3"), owner, primaries))
    }

    @Test
    fun `a supporting guardian's Resolved, another status, or none does not end it`() {
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.RESOLVED, "uid-s"), owner, primaries))
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.ACKNOWLEDGED, owner), owner, primaries))
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(StatusRecord(AlertStatus.ACTIVE, owner), owner, primaries))
        assertFalse(PanicAlertDecider.resolvedByWearerOrPrimary(null, owner, primaries))
    }

    // ── From the records to the facts ────────────────────────────────────────

    private fun facts(
        records: PanicRecords = PanicRecords(),
        me: String? = "uid-p1",
        opened: Boolean = false,
        ackedHere: Boolean = false
    ) = PanicAlertDecider.factsFor(7, records, me, owner, primaries, opened, ackedHere, panicAgeMs = 1_000)

    @Test
    fun `the tier is whether this account is in a primary slot now`() {
        assertEquals(PRIMARY, facts(me = "uid-p1").tier)
        assertEquals(SUPPORTING, facts(me = "uid-s").tier)
        assertEquals(SUPPORTING, facts(me = null).tier)
    }

    @Test
    fun `acknowledgements are sorted into own, primary and any`() {
        val bySupporting = facts(PanicRecords(acks = mapOf(7L to mapOf("uid-s" to 1L))))
        assertEquals(listOf(false, false, true), listOf(bySupporting.ownAck, bySupporting.anyPrimaryAck, bySupporting.anyAck))
        assertEquals(ALARM, PanicAlertDecider.decide(bySupporting))

        val byOtherPrimary = facts(PanicRecords(acks = mapOf(7L to mapOf("uid-p2" to 1L))))
        assertEquals(listOf(false, true, true), listOf(byOtherPrimary.ownAck, byOtherPrimary.anyPrimaryAck, byOtherPrimary.anyAck))

        val another = facts(PanicRecords(acks = mapOf(8L to mapOf("uid-p2" to 1L))))
        assertFalse("another panic's acknowledgement", another.anyAck)
    }

    @Test
    fun `an Acknowledge tapped on this phone counts before its write comes back`() {
        val f = facts(ackedHere = true)
        assertTrue(f.ownAck && f.anyPrimaryAck && f.anyAck)
        assertEquals(HANDLED, PanicAlertDecider.decide(f))

        val supporting = facts(me = "uid-s", ackedHere = true)
        assertTrue(supporting.ownAck && supporting.anyAck)
        assertFalse(supporting.anyPrimaryAck)
    }

    @Test
    fun `an acknowledgement left by a guardian who is no longer primary counts only as any`() {
        val f = facts(PanicRecords(acks = mapOf(7L to mapOf("uid-p3" to 1L))))
        assertFalse(f.anyPrimaryAck)
        assertTrue(f.anyAck)
        assertEquals(ALARM, PanicAlertDecider.decide(f))
    }

    @Test
    fun `the records' Resolved is judged by its writer`() {
        val noBy = facts(PanicRecords(statuses = mapOf(7L to StatusRecord(AlertStatus.RESOLVED))))
        assertFalse(noBy.resolvedByRightPerson)
        assertEquals(ALARM, PanicAlertDecider.decide(noBy))

        val byWearer = facts(PanicRecords(statuses = mapOf(7L to StatusRecord(AlertStatus.RESOLVED, owner))))
        assertTrue(byWearer.resolvedByRightPerson)
        assertEquals(HANDLED, PanicAlertDecider.decide(byWearer))
    }

    // ── The wearer's cancel on the band (2026-12-17) ─────────────────────────

    @Test
    fun `a check-in after the panic stops a primary guardian's alarm`() {
        assertEquals(ALARM, PanicAlertDecider.decide(facts()))

        val cancelled = PanicAlertDecider.factsFor(
            7, PanicRecords(), "uid-p1", owner, listOf("uid-p1"), opened = false, ackedHere = false,
            panicAgeMs = 1_000, newestCheckInSequenceId = 9
        )
        assertTrue(cancelled.cancelledOnBand)
        assertEquals(HANDLED, PanicAlertDecider.decide(cancelled))
    }

    @Test
    fun `a check-in after the panic ends a supporting guardian's wait too`() {
        assertEquals(HANDLED, decide(PanicAlertFacts(tier = SUPPORTING, cancelledOnBand = true)))
    }

    @Test
    fun `a check-in before the panic, or none, does not cancel it`() {
        assertFalse(PanicAlertDecider.cancelledOnBand(7, null))
        assertFalse(PanicAlertDecider.cancelledOnBand(7, 6))
        assertFalse(PanicAlertDecider.cancelledOnBand(7, 7))
        assertTrue(PanicAlertDecider.cancelledOnBand(7, 8))
    }

    @Test
    fun `a cancelled panic past its window is still ENDED`() {
        assertEquals(ENDED, decide(PanicAlertFacts(tier = PRIMARY, cancelledOnBand = true, panicAgeMs = window)))
    }

    @Test
    fun `the newest check-in is read from check-ins only`() {
        fun alert(type: String, seq: Long) = Alert(type = type, sequenceId = seq)
        assertNull(PanicAlertDecider.newestCheckIn(emptyList()))
        assertNull(
            PanicAlertDecider.newestCheckIn(
                listOf(alert("PANIC", 5), alert("TRACKING_UPDATE", 6), alert("LOW_BATTERY", 7))
            )
        )
        assertEquals(
            9L,
            PanicAlertDecider.newestCheckIn(
                listOf(alert("TRACKING_UPDATE", 10), alert("CHECKIN", 9), alert("PANIC", 8), alert("CHECKIN", 3))
            )
        )
    }

    @Test
    fun `the sound stops after five minutes of ringing`() {
        val cap = PanicAlertDecider.SOUND_CAP_MS
        assertTrue(PanicAlertDecider.soundAllowed(1_000, 1_000))
        assertTrue(PanicAlertDecider.soundAllowed(1_000, 1_000 + cap - 1))
        assertFalse(PanicAlertDecider.soundAllowed(1_000, 1_000 + cap))
    }
}
