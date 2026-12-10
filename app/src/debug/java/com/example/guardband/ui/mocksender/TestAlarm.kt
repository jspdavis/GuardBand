package com.example.guardband.ui.mocksender

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.guardband.R
import com.example.guardband.ui.notifications.AlarmPlayer
import com.example.guardband.ui.notifications.AlertNotifier

/**
 * The Mock Sender's "Test alarm" (debug builds only, so it is not in the
 * release dex): what a primary guardian's phone does for a panic, for
 * [DURATION_MS], on this one phone, with no band, no Circle and no write.
 *
 * It uses the real pieces: [AlarmPlayer] (the alarm stream, looping, the
 * phone's own alarm volume) and the real panic alarm channel
 * ([AlertNotifier.CHANNEL_PANIC_ALARM]: high importance, its repeating
 * vibration, insistent). Only the notification's words are its own, and
 * they name no one. Without notification permission the sound still plays;
 * the vibration comes from the notification, so it is missing then.
 */
class TestAlarm(context: Context) {

    private val context = context.applicationContext
    private val player = AlarmPlayer(this.context)
    private val notifier = AlertNotifier(this.context)
    private val manager = NotificationManagerCompat.from(this.context)

    var isPlaying: Boolean = false
        private set

    /** Starts the sound and posts the alarm notification. */
    fun start() {
        if (isPlaying) return
        isPlaying = true
        notifier.ensureChannels()
        post()
        player.play()
    }

    /** Stops the sound and takes the notification (and its vibration) away. */
    fun stop() {
        if (!isPlaying) return
        isPlaying = false
        player.stop()
        manager.cancel(TAG, ID)
    }

    private fun post() {
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val notification = NotificationCompat.Builder(context, AlertNotifier.CHANNEL_PANIC_ALARM)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(context.getString(R.string.mock_sender_test_alarm_title))
            .setContentText(context.getString(R.string.mock_sender_test_alarm_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .build()
            .apply { flags = flags or Notification.FLAG_INSISTENT }
        try {
            manager.notify(TAG, ID, notification)
        } catch (e: SecurityException) {
            // Revoked between the check and the post: the sound still plays.
        }
    }

    companion object {
        /** Long enough to feel the vibration pattern come round once or twice. */
        const val DURATION_MS = 5_000L
        private const val TAG = "mock_test_alarm"
        private const val ID = 1
    }
}
