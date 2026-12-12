package com.example.guardband.ui.notifications

import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * The panic alarm's sound (Batch C1): the sound chosen in Settings → Alert
 * notifications ([AlarmSoundPrefs]; the phone's own alarm sound by default),
 * looping, on the **alarm stream** (`USAGE_ALARM`), so it follows the alarm
 * volume and plays when the phone allows alarms in Do Not Disturb. It never
 * changes a volume: an alarm volume of zero is the person's choice.
 *
 * Two modes, one setup (attributes, looping, focus, the fallback chain):
 * - [Mode.ALARM], the real alarm ([play]). It reads the choice each time it
 *   starts, so a new choice applies to the next alarm and never to one
 *   already ringing. A chosen tone that fails to load falls back to the
 *   phone's alarm sound, ringtone, then notification sound
 *   ([AlarmSoundCandidates]). It stops every preview before it starts
 *   ([AlarmPlayback]).
 * - [Mode.PREVIEW], the picker's preview ([preview]): plays exactly what an
 *   alarm with that sound would, on the same stream. It refuses to start
 *   while a real alarm sounds, and stops itself when it loses audio focus
 *   or a real alarm starts. It never touches a real alarm.
 *
 * Needs no permission: `MediaPlayer` without `setWakeMode` (which would need
 * `WAKE_LOCK`), and transient audio focus, which only asks other audio to
 * pause or duck. Vibration is the notification channel's, not this class's
 * (a vibration loop here would need `VIBRATE`).
 *
 * [play], [preview] and [stop] are idempotent; main thread only. The 5-minute
 * cap is the service's ([PanicAlarmReconciler]), not this class's. Logs
 * failures by kind only.
 */
class AlarmPlayer(
    context: Context,
    private val mode: Mode = Mode.ALARM,
    private val sounds: AlarmSoundPrefs = AlarmSoundPrefs.from(context),
    private val playback: AlarmPlayback = AlarmPlayback.shared
) {

    enum class Mode { ALARM, PREVIEW }

    private val context = context.applicationContext
    private val audio = this.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    /** What a real alarm calls to silence this player's preview. */
    private val previewHandle = AlarmPlayback.Preview { stop() }

    /** A preview gives way to any other audio that takes focus, a real alarm included. */
    private val previewFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
        ) stop()
    }

    val isPlaying: Boolean get() = player != null

    /** What is playing, for tests: the URI that started, after any fallback. */
    internal var playingUri: Uri? = null
        private set

    /** The real alarm: loops the saved sound. Does nothing in [Mode.PREVIEW]. */
    fun play() {
        if (mode != Mode.ALARM || player != null) return
        playback.alarmStarting(this)
        if (!start(alarmSources())) {
            playback.alarmStopped(this)
            Log.w(TAG, "No alarm sound could be played")
        }
    }

    /**
     * A preview of [sound], replacing any preview this player was playing.
     * False, and silent, in [Mode.ALARM], while a real alarm sounds, or when
     * nothing could be played.
     */
    fun preview(sound: AlarmSound): Boolean {
        if (mode != Mode.PREVIEW) return false
        stop()
        if (!playback.mayPreview()) return false
        if (!start(AlarmSoundCandidates.of(sound))) {
            Log.w(TAG, "No preview sound could be played")
            return false
        }
        playback.previewStarted(previewHandle)
        return true
    }

    fun stop() {
        val current = player ?: return
        player = null
        playingUri = null
        try {
            current.stop()
        } catch (e: IllegalStateException) {
            // Never started; releasing is all that is left.
        }
        current.release()
        abandonFocus()
        when (mode) {
            Mode.ALARM -> playback.alarmStopped(this)
            Mode.PREVIEW -> playback.previewStopped(previewHandle)
        }
    }

    /** What the real alarm tries, in order: the saved choice, then the phone's chain. */
    internal fun alarmSources(): List<AlarmSoundSource> = AlarmSoundCandidates.of(sounds.choice)

    /** Tries each source until one plays, looping. True once one started. */
    private fun start(sources: List<AlarmSoundSource>): Boolean {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        for (uri in sources.mapNotNull(::uriOf).distinct()) {
            val candidate = MediaPlayer()
            try {
                candidate.setAudioAttributes(attributes)
                candidate.setDataSource(context, uri)
                candidate.isLooping = true
                candidate.prepare()
                requestFocus(attributes)
                candidate.start()
                player = candidate
                playingUri = uri
                return true
            } catch (e: Exception) {
                candidate.release()
            }
        }
        return false
    }

    /**
     * A bundled tone's `android.resource` URI, or one of the phone's
     * `settings://` defaults, not the files behind them: the system serves
     * its cached copy, so no storage permission is needed even when the person
     * chose a sound file of their own.
     */
    private fun uriOf(source: AlarmSoundSource): Uri? = when (source) {
        is AlarmSoundSource.Bundled -> Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(source.resId.toString())
            .build()
        AlarmSoundSource.PhoneDefault.ALARM -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        AlarmSoundSource.PhoneDefault.RINGTONE -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        AlarmSoundSource.PhoneDefault.NOTIFICATION ->
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    private fun requestFocus(attributes: AudioAttributes) {
        val manager = audio ?: return
        val listener = if (mode == Mode.PREVIEW) previewFocusListener else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val builder = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
            if (listener != null) builder.setOnAudioFocusChangeListener(listener, Handler(Looper.getMainLooper()))
            val request = builder.build()
            focus = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(listener, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    private fun abandonFocus() {
        val manager = audio ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focus?.let { manager.abandonAudioFocusRequest(it) }
            focus = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(if (mode == Mode.PREVIEW) previewFocusListener else null)
        }
    }

    private companion object {
        const val TAG = "AlarmPlayer"
    }
}
