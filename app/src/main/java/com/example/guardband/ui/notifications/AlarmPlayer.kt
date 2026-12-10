package com.example.guardband.ui.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log

/**
 * The panic alarm's sound (Batch C1): the phone's own alarm sound, looping,
 * on the **alarm stream** (`USAGE_ALARM`), so it follows the alarm volume and
 * plays when the phone allows alarms in Do Not Disturb. It never changes a
 * volume: an alarm volume of zero is the person's choice.
 *
 * Needs no permission: `MediaPlayer` without `setWakeMode` (which would need
 * `WAKE_LOCK`), and transient audio focus, which only asks other audio to
 * pause or duck. Vibration is the notification channel's, not this class's
 * (a vibration loop here would need `VIBRATE`).
 *
 * [play] and [stop] are idempotent; main thread only. The 5-minute cap is
 * the service's ([PanicAlarmReconciler]), not this class's. Logs failures by
 * kind only.
 */
class AlarmPlayer(context: Context) {

    private val context = context.applicationContext
    private val audio = this.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    val isPlaying: Boolean get() = player != null

    fun play() {
        if (player != null) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        for (uri in soundCandidates()) {
            val candidate = MediaPlayer()
            try {
                candidate.setAudioAttributes(attributes)
                candidate.setDataSource(context, uri)
                candidate.isLooping = true
                candidate.prepare()
                requestFocus(attributes)
                candidate.start()
                player = candidate
                return
            } catch (e: Exception) {
                candidate.release()
            }
        }
        Log.w(TAG, "No alarm sound could be played")
    }

    fun stop() {
        val current = player ?: return
        player = null
        try {
            current.stop()
        } catch (e: IllegalStateException) {
            // Never started; releasing is all that is left.
        }
        current.release()
        abandonFocus()
    }

    /**
     * The phone's alarm sound, else its ringtone, else its notification sound.
     * The `settings://` defaults, not the files behind them: the system serves
     * its cached copy, so no storage permission is needed even when the person
     * chose a sound file of their own.
     */
    private fun soundCandidates(): List<Uri> = listOfNotNull(
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    ).distinct()

    private fun requestFocus(attributes: AudioAttributes) {
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .build()
            focus = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    private fun abandonFocus() {
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focus?.let { manager.abandonAudioFocusRequest(it) }
            focus = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    private companion object {
        const val TAG = "AlarmPlayer"
    }
}
