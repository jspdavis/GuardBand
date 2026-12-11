package com.example.guardband.ui.notifications

import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.ui.alert.AlertListItem
import com.example.guardband.ui.alert.AlertUiState
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The inbox's filter chips: which alerts each one keeps, and the day headings left. */
class InboxFilterTest {

    private val panic = alert(1, "PANIC")
    private val checkIn = alert(2, "CHECKIN")
    private val lowBattery = alert(3, "LOW_BATTERY")
    private val unknown = alert(4, "SOMETHING_NEW")

    @Test
    fun `All keeps every alert, an unknown type included`() {
        listOf(panic, checkIn, lowBattery, unknown).forEach {
            assertTrue(InboxFilter.ALL.matches(it))
        }
    }

    @Test
    fun `each type chip keeps its own type only`() {
        assertTrue(InboxFilter.PANIC.matches(panic))
        assertFalse(InboxFilter.PANIC.matches(checkIn))
        assertTrue(InboxFilter.CHECKIN.matches(checkIn))
        assertFalse(InboxFilter.CHECKIN.matches(lowBattery))
        assertTrue(InboxFilter.LOW_BATTERY.matches(lowBattery))
        assertFalse(InboxFilter.LOW_BATTERY.matches(panic))
    }

    @Test
    fun `an unknown type shows under All only`() {
        assertFalse(InboxFilter.PANIC.matches(unknown))
        assertFalse(InboxFilter.CHECKIN.matches(unknown))
        assertFalse(InboxFilter.LOW_BATTERY.matches(unknown))
    }

    @Test
    fun `a day with nothing left after the filter gets no heading`() {
        val today = alert(10, "CHECKIN", timestamp = "2026-12-11T04:00:00Z")
        val yesterday = alert(9, "PANIC", timestamp = "2026-12-10T04:00:00Z")
        val state = AlertUiState(
            history = listOf(today, yesterday),
            nowMillis = 1_796_985_960_000L // 2026-12-11T10:46Z
        )
        val utc = TimeZone.getTimeZone("UTC")

        val all = state.historyItems(utc)
        val panics = state.historyItems(utc, InboxFilter.PANIC::matches)

        assertEquals(2, all.count { it is AlertListItem.Header })
        assertEquals(1, panics.count { it is AlertListItem.Header })
        assertEquals(
            listOf(9L),
            panics.filterIsInstance<AlertListItem.Row>().map { it.row.alert.sequenceId }
        )
    }
}
