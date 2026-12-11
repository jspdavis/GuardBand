package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AlertWindow]: the typed reads merged into the alert screens' window, with
 * no tracking update counted against it (2026-12-11).
 */
class AlertWindowTest {

    private fun read(vararg alerts: Alert, malformed: Int = 0) = AlertHistory(
        alerts = alerts.sortedByDescending { it.sequenceId },
        rawCount = alerts.size + malformed,
        malformedCount = malformed
    )

    @Test
    fun `the three reads merge newest first`() {
        val merged = AlertWindow.merge(
            listOf(
                read(alert(9, "PANIC"), alert(2, "PANIC")),
                read(alert(7, "CHECKIN")),
                read(alert(5, "LOW_BATTERY"))
            ),
            limit = 100
        )

        assertEquals(listOf(9L, 7L, 5L, 2L), merged.alerts.map { it.sequenceId })
    }

    @Test
    fun `the merge is cut to the newest limit`() {
        val merged = AlertWindow.merge(
            listOf(read(alert(9, "PANIC"), alert(2, "PANIC")), read(alert(7, "CHECKIN"), alert(1, "CHECKIN"))),
            limit = 3
        )

        assertEquals(listOf(9L, 7L, 2L), merged.alerts.map { it.sequenceId })
    }

    @Test
    fun `the counts are the reads' sums, before the cut`() {
        val merged = AlertWindow.merge(
            listOf(read(alert(9, "PANIC"), malformed = 2), read(alert(7, "CHECKIN"), alert(6, "CHECKIN"))),
            limit = 1
        )

        assertEquals(5, merged.rawCount)
        assertEquals(2, merged.malformedCount)
        assertEquals(1, merged.alerts.size)
    }

    @Test
    fun `a tracking update never reaches the window, and a shared entry is kept once`() {
        val merged = AlertWindow.merge(
            listOf(read(alert(4, "PANIC"), alert(5, "TRACKING_UPDATE")), read(alert(4, "PANIC"))),
            limit = 100
        )

        assertEquals(listOf(4L), merged.alerts.map { it.sequenceId })
    }

    @Test
    fun `no limit means no cut`() {
        val reads = listOf(read(alert(3, "PANIC"), alert(2, "PANIC"), alert(1, "PANIC")))

        assertEquals(3, AlertWindow.merge(reads, limit = 0).alerts.size)
        assertEquals(3, AlertWindow.merge(reads, limit = Int.MAX_VALUE).alerts.size)
    }

    @Test
    fun `the shown types are every v1 type but tracking`() {
        assertEquals(
            AlertType.entries.filter { it != AlertType.TRACKING_UPDATE }.toSet(),
            AlertWindow.SHOWN_TYPES.toSet()
        )
    }

    // ── of: what the typed queries would return ───────────────────────────────

    @Test
    fun `a panic outlives any amount of tracking after it`() {
        val history = listOf(alert(1, "PANIC")) + (2L..201L).map { alert(it, "TRACKING_UPDATE") }

        val window = AlertWindow.of(history, limit = 100)

        assertEquals(listOf(1L), window.alerts.map { it.sequenceId })
    }

    @Test
    fun `each type keeps its newest limit, and the union its newest limit`() {
        val panics = (1L..5L).map { alert(it, "PANIC") }
        val checkIns = (6L..10L).map { alert(it, "CHECKIN") }

        val window = AlertWindow.of(panics + checkIns, limit = 3)

        assertEquals(listOf(10L, 9L, 8L), window.alerts.map { it.sequenceId })
        // Three per type were read: what limitToLast(3) on each query returns.
        assertEquals(6, window.rawCount)
    }

    @Test
    fun `an empty history is an empty window`() {
        val window = AlertWindow.of(emptyList(), limit = 100)

        assertTrue(window.alerts.isEmpty())
        assertEquals(0, window.rawCount)
    }
}
