package com.example.guardband.data.repository

import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.StatusRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `incidentStatus/{band}` and `incidentAcks/{band}` as a snapshot's plain value (Batch C1). */
class PanicRecordParserTest {

    @Test
    fun `statuses keep their writer, and one with no by has none`() {
        val parsed = PanicRecordParser.statuses(
            mapOf(
                "12" to mapOf("status" to "RESOLVED", "updatedAt" to 5L, "by" to "uid-w"),
                "9" to mapOf("status" to "ACKNOWLEDGED", "updatedAt" to 4L)
            )
        )
        assertEquals(
            mapOf(12L to StatusRecord(AlertStatus.RESOLVED, "uid-w"), 9L to StatusRecord(AlertStatus.ACKNOWLEDGED, null)),
            parsed
        )
    }

    @Test
    fun `an unreadable status entry is skipped, an unknown value reads as Active, a blank by as none`() {
        val parsed = PanicRecordParser.statuses(
            mapOf(
                "x1" to mapOf("status" to "RESOLVED"),
                "3" to "RESOLVED",
                "4" to mapOf("status" to "DONE", "by" to " ")
            )
        )
        assertEquals(mapOf(4L to StatusRecord(AlertStatus.ACTIVE, null)), parsed)
    }

    @Test
    fun `no node reads as no statuses and no acknowledgements`() {
        assertTrue(PanicRecordParser.statuses(null).isEmpty())
        assertTrue(PanicRecordParser.acks(null).isEmpty())
        assertTrue(PanicRecordParser.acks("odd").isEmpty())
    }

    @Test
    fun `acknowledgements by panic and guardian, a missing time counting at 0`() {
        val parsed = PanicRecordParser.acks(
            mapOf(
                "12" to mapOf("uid-a" to mapOf("at" to 100L), "uid-b" to mapOf("at" to 101.0), "uid-c" to true),
                "13" to emptyMap<String, Any>(),
                "x" to mapOf("uid-a" to mapOf("at" to 1L))
            )
        )
        assertEquals(mapOf(12L to mapOf("uid-a" to 100L, "uid-b" to 101L, "uid-c" to 0L)), parsed)
    }
}
