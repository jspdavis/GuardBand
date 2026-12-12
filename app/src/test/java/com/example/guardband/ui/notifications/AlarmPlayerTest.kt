package com.example.guardband.ui.notifications

import android.app.Application
import android.content.ContentResolver
import android.media.RingtoneManager
import android.net.Uri
import com.example.guardband.R
import com.example.guardband.testing.FakeAlarmSoundPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.IOException

/**
 * The alarm plays the saved sound, read when it starts; a preview and a real
 * alarm never overlap, and a preview never stops an alarm. MediaPlayer is
 * Robolectric's shadow, told every sound exists.
 */
@RunWith(RobolectricTestRunner::class)
class AlarmPlayerTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val prefs = FakeAlarmSoundPrefs()
    private val playback = AlarmPlayback()

    private fun alarm() = AlarmPlayer(app, AlarmPlayer.Mode.ALARM, prefs, playback)
    private fun previewer() = AlarmPlayer(app, AlarmPlayer.Mode.PREVIEW, prefs, playback)

    @Before
    fun everySoundExists() {
        val info = ShadowMediaPlayer.MediaInfo(1_000, 0)
        val uris = AlarmSound.entries.mapNotNull { it.rawRes }.map(::rawUri) + phoneUris()
        uris.forEach { ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, it), info) }
    }

    @Test
    fun `the alarm tries the saved sound first`() {
        prefs.choice = AlarmSound.CHIME

        assertEquals(AlarmSoundSource.Bundled(R.raw.alarm_chime), alarm().alarmSources().first())
    }

    @Test
    fun `with nothing chosen the alarm plays the phone's chain, as before`() {
        assertEquals(AlarmSoundCandidates.PHONE_CHAIN, alarm().alarmSources())
    }

    @Test
    fun `the choice is read each time, so a new one applies to the next alarm`() {
        val player = alarm()
        prefs.choice = AlarmSound.SIREN
        assertEquals(AlarmSoundSource.Bundled(R.raw.alarm_siren), player.alarmSources().first())

        prefs.choice = AlarmSound.BUZZER
        assertEquals(AlarmSoundSource.Bundled(R.raw.alarm_buzzer), player.alarmSources().first())
    }

    @Test
    fun `the alarm plays and marks itself ringing until stopped`() {
        prefs.choice = AlarmSound.PULSE
        val player = alarm()

        player.play()
        assertTrue(player.isPlaying)
        assertTrue(playback.ringing.value)

        player.stop()
        assertFalse(player.isPlaying)
        assertFalse(playback.ringing.value)
    }

    @Test
    fun `a new choice does not touch an alarm already ringing`() {
        prefs.choice = AlarmSound.SIREN
        val player = alarm()
        player.play()

        prefs.choice = AlarmSound.CHIME
        player.play()

        assertTrue(player.isPlaying)
        assertTrue(playback.ringing.value)
    }

    @Test
    fun `a preview plays and is not a ringing alarm`() {
        val preview = previewer()

        assertTrue(preview.preview(AlarmSound.TWO_TONE))
        assertTrue(preview.isPlaying)
        assertFalse(playback.ringing.value)
    }

    @Test
    fun `a real alarm stops a playing preview before it starts`() {
        val preview = previewer()
        preview.preview(AlarmSound.SIREN)

        val real = alarm()
        real.play()

        assertFalse(preview.isPlaying)
        assertTrue(real.isPlaying)
    }

    @Test
    fun `no preview starts while a real alarm rings`() {
        alarm().play()
        val preview = previewer()

        assertFalse(preview.preview(AlarmSound.SIREN))
        assertFalse(preview.isPlaying)
    }

    @Test
    fun `stopping a preview never stops the alarm`() {
        val real = alarm()
        real.play()
        val preview = previewer()
        preview.preview(AlarmSound.SIREN)

        preview.stop()

        assertTrue(real.isPlaying)
        assertTrue(playback.ringing.value)
    }

    @Test
    fun `a second preview replaces the first on the same player`() {
        val preview = previewer()
        preview.preview(AlarmSound.SIREN)

        assertTrue(preview.preview(AlarmSound.CHIME))
        assertTrue(preview.isPlaying)

        preview.stop()
        assertFalse(preview.isPlaying)
    }

    @Test
    fun `each mode refuses the other's call`() {
        val preview = previewer()
        preview.play()
        assertFalse(preview.isPlaying)
        assertFalse(playback.ringing.value)

        assertFalse(alarm().preview(AlarmSound.SIREN))
    }

    @Test
    fun `the alarm plays the saved tone itself`() {
        prefs.choice = AlarmSound.CHIME
        val player = alarm()

        player.play()

        assertEquals(rawUri(R.raw.alarm_chime), player.playingUri)
    }

    @Test
    fun `with nothing chosen the alarm plays the phone's alarm sound`() {
        val player = alarm()

        player.play()

        assertEquals(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), player.playingUri)
    }

    @Test
    fun `a chosen tone that cannot load falls back to the phone's alarm sound`() {
        prefs.choice = AlarmSound.SIREN
        ShadowMediaPlayer.addException(DataSource.toDataSource(app, rawUri(R.raw.alarm_siren)), IOException("unreadable"))
        val player = alarm()

        player.play()

        assertTrue(player.isPlaying)
        assertEquals(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), player.playingUri)
    }

    @Test
    fun `a preview plays the same sound an alarm would`() {
        val preview = previewer()

        preview.preview(AlarmSound.BUZZER)

        assertEquals(rawUri(R.raw.alarm_buzzer), preview.playingUri)
    }

    @Test
    fun `an alarm with nothing playable leaves nothing marked ringing`() {
        prefs.choice = AlarmSound.PULSE
        (listOf(rawUri(R.raw.alarm_pulse)) + phoneUris()).forEach {
            ShadowMediaPlayer.addException(DataSource.toDataSource(app, it), IOException("unreadable"))
        }
        val player = alarm()

        player.play()

        assertFalse(player.isPlaying)
        assertFalse(playback.ringing.value)
        assertTrue(playback.mayPreview())
    }

    private fun rawUri(res: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(app.packageName)
        .appendPath(res.toString())
        .build()

    private fun phoneUris(): List<Uri> = listOf(
        RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION
    ).map { RingtoneManager.getDefaultUri(it) }
}
