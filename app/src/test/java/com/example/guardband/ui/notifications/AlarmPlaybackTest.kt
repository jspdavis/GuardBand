package com.example.guardband.ui.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A real alarm silences previews first and blocks new ones; a preview never touches an alarm. */
class AlarmPlaybackTest {

    private val playback = AlarmPlayback()

    private class CountingPreview : AlarmPlayback.Preview {
        var stops = 0
        override fun stopPreview() {
            stops++
        }
    }

    @Test
    fun `nothing is ringing at first, and a preview may start`() {
        assertFalse(playback.ringing.value)
        assertTrue(playback.mayPreview())
    }

    @Test
    fun `a starting alarm stops every playing preview`() {
        val one = CountingPreview()
        val two = CountingPreview()
        playback.previewStarted(one)
        playback.previewStarted(two)

        playback.alarmStarting(Any())

        assertEquals(1, one.stops)
        assertEquals(1, two.stops)
    }

    @Test
    fun `a preview that already stopped is not stopped again`() {
        val preview = CountingPreview()
        playback.previewStarted(preview)
        playback.previewStopped(preview)

        playback.alarmStarting(Any())

        assertEquals(0, preview.stops)
    }

    @Test
    fun `a preview that stops itself when told does not break the loop`() {
        val other = CountingPreview()
        lateinit var selfRemoving: AlarmPlayback.Preview
        selfRemoving = AlarmPlayback.Preview { playback.previewStopped(selfRemoving) }
        playback.previewStarted(selfRemoving)
        playback.previewStarted(other)

        playback.alarmStarting(Any())

        assertEquals(1, other.stops)
    }

    @Test
    fun `while an alarm rings no preview may start`() {
        val alarm = Any()
        playback.alarmStarting(alarm)

        assertTrue(playback.ringing.value)
        assertFalse(playback.mayPreview())
    }

    @Test
    fun `once the alarm stops previews may start again`() {
        val alarm = Any()
        playback.alarmStarting(alarm)
        playback.alarmStopped(alarm)

        assertFalse(playback.ringing.value)
        assertTrue(playback.mayPreview())
    }

    @Test
    fun `ringing holds until every alarm has stopped`() {
        val service = Any()
        val testAlarm = Any()
        playback.alarmStarting(service)
        playback.alarmStarting(testAlarm)

        playback.alarmStopped(testAlarm)
        assertTrue(playback.ringing.value)

        playback.alarmStopped(service)
        assertFalse(playback.ringing.value)
    }

    @Test
    fun `a preview starting or stopping never changes an alarm`() {
        val alarm = Any()
        playback.alarmStarting(alarm)
        val preview = CountingPreview()

        playback.previewStarted(preview)
        playback.previewStopped(preview)

        assertTrue(playback.ringing.value)
    }
}
