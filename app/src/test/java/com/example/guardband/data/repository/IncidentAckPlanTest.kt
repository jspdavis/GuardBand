package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which acknowledgement paths a leave, a removal and the panic records wipe delete (Batch C1). */
class IncidentAckPlanTest {

    private val acks = mapOf(
        1L to mapOf("uid-g" to 10L, "uid-h" to 11L),
        2L to mapOf("uid-h" to 12L),
        3L to mapOf("uid-g" to 13L)
    )

    @Test
    fun `a member's deletions are its own entries only, one per panic`() {
        assertEquals(
            mapOf("incidentAcks/bandA/1/uid-g" to null, "incidentAcks/bandA/3/uid-g" to null),
            IncidentAckPlan.memberDeletions("bandA", acks, "uid-g")
        )
    }

    @Test
    fun `a member with no acknowledgements deletes nothing`() {
        assertTrue(IncidentAckPlan.memberDeletions("bandA", acks, "uid-z").isEmpty())
    }

    @Test
    fun `the wipe deletes every entry, never a panic or the band whole`() {
        assertEquals(
            setOf(
                "incidentAcks/bandA/1/uid-g", "incidentAcks/bandA/1/uid-h",
                "incidentAcks/bandA/2/uid-h", "incidentAcks/bandA/3/uid-g"
            ),
            IncidentAckPlan.allDeletions("bandA", acks).keys
        )
        assertTrue(IncidentAckPlan.allDeletions("bandA", acks).values.all { it == null })
    }
}
