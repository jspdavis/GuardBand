package com.example.guardband.ui.notifications

import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.ui.notifications.PanicAlertLevel.ALARM
import com.example.guardband.ui.notifications.PanicAlertLevel.ENDED
import com.example.guardband.ui.notifications.PanicAlertLevel.HANDLED
import com.example.guardband.ui.notifications.PanicAlertLevel.PENDING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the watch does with each decision (Batch C1): first sight, the latch, the cap, the end. */
class PanicAlarmReconcilerTest {

    private val panic = alert(7, "PANIC", deviceId = "bandX")
    private val cap = PanicAlertDecider.SOUND_CAP_MS

    private fun fresh() = mapOf(7L to TrackedPanic(panic, firstSeenMs = 0))
    private fun step(tracked: Map<Long, TrackedPanic>, level: PanicAlertLevel, now: Long = 0) =
        PanicAlarmReconciler.step(tracked, mapOf(7L to level), now)

    @Test
    fun `first sight of an alarm rings, insistent`() {
        val s = step(fresh(), ALARM, now = 100)
        assertEquals(listOf(PanicAlarmAction.PostAlarm(panic, insistent = true)), s.actions)
        assertEquals(PanicPhase.RINGING, s.tracked.getValue(7).phase)
        assertEquals(100L, s.tracked.getValue(7).ringingSinceMs)
        assertTrue(s.sounding)
    }

    @Test
    fun `first sight of anything else is the normal notification, and nothing sounds`() {
        for (level in listOf(PENDING, HANDLED)) {
            val s = step(fresh(), level)
            assertEquals(listOf(PanicAlarmAction.PostNormal(panic)), s.actions)
            assertEquals(PanicPhase.NORMAL, s.tracked.getValue(7).phase)
            assertFalse(s.sounding)
        }
        val ended = step(fresh(), ENDED)
        assertEquals(listOf(PanicAlarmAction.PostNormal(panic)), ended.actions)
        assertTrue("an ended panic is not kept", ended.tracked.isEmpty())
    }

    @Test
    fun `ringing goes on with no new post until something stops it`() {
        val ringing = step(fresh(), ALARM).tracked
        val again = step(ringing, ALARM, now = 60_000)
        assertTrue(again.actions.isEmpty())
        assertTrue(again.sounding)
    }

    @Test
    fun `a stop calms the notification and drops the panic, so it never rings again`() {
        val ringing = step(fresh(), ALARM).tracked
        for (level in listOf(HANDLED, PENDING, ENDED)) {
            val stopped = step(ringing, level, now = 1_000)
            assertEquals(listOf(PanicAlarmAction.PostCalm(panic)), stopped.actions)
            assertTrue(stopped.tracked.isEmpty())
            assertFalse(stopped.sounding)
            // The latch: an acknowledgement that disappears afterwards finds nothing to ring.
            assertTrue(step(stopped.tracked, ALARM).actions.isEmpty())
        }
    }

    @Test
    fun `at five minutes the sound and vibration stop but the alarm notification stays`() {
        val ringing = step(fresh(), ALARM, now = 0).tracked
        assertTrue(step(ringing, ALARM, now = cap - 1).sounding)

        val capped = step(ringing, ALARM, now = cap)
        assertEquals(listOf(PanicAlarmAction.PostAlarm(panic, insistent = false)), capped.actions)
        assertEquals(PanicPhase.RINGING_CAPPED, capped.tracked.getValue(7).phase)
        assertFalse(capped.sounding)

        val later = step(capped.tracked, ALARM, now = cap + 60_000)
        assertTrue("nothing new while capped", later.actions.isEmpty())
        assertFalse(later.sounding)

        val handled = step(capped.tracked, HANDLED, now = cap + 90_000)
        assertEquals(listOf(PanicAlarmAction.PostCalm(panic)), handled.actions)
        assertTrue(handled.tracked.isEmpty())
    }

    @Test
    fun `a panic that never rang may start ringing, if its guardian is made primary while it is live`() {
        val normal = step(fresh(), PENDING).tracked
        val promoted = step(normal, ALARM, now = 5_000)
        assertEquals(listOf(PanicAlarmAction.PostAlarm(panic, insistent = true)), promoted.actions)
        assertEquals(5_000L, promoted.tracked.getValue(7).ringingSinceMs)
    }

    @Test
    fun `a normal panic that ends is dropped quietly`() {
        val normal = step(fresh(), PENDING).tracked
        val ended = step(normal, ENDED)
        assertTrue(ended.actions.isEmpty())
        assertTrue(ended.tracked.isEmpty())
    }

    @Test
    fun `the band sounds while any one of its panics is ringing`() {
        val other = alert(9, "PANIC", deviceId = "bandX")
        val tracked = mapOf(7L to TrackedPanic(panic, 0), 9L to TrackedPanic(other, 0))
        val s = PanicAlarmReconciler.step(tracked, mapOf(7L to HANDLED, 9L to ALARM), 0)
        assertTrue(s.sounding)
        assertEquals(PanicPhase.NORMAL, s.tracked.getValue(7).phase)
        assertEquals(PanicPhase.RINGING, s.tracked.getValue(9).phase)
    }
}
