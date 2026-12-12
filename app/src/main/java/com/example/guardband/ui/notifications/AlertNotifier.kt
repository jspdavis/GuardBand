package com.example.guardband.ui.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.guardband.R
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.home.HomeActivity
import com.example.guardband.ui.home.HomeLaunchTarget
import com.example.guardband.ui.track.BandStatus

/**
 * Posts GuardBand's notifications: one per band alert, the summary, and the
 * watch service's ongoing one. The thin Android layer; which alerts to post
 * is [AlertNotificationDecider]'s.
 *
 * **What a notification may say:** the alert's type, its time and the
 * band's battery, and for a guarded band the Circle's name (2026-12-06). Never
 * coordinates, an address, a map link, a person's name, the profile photo,
 * the device id or an email. (The band id rides only inside the tap's
 * immutable PendingIntent, so Alert history opens on the band that alerted;
 * it is never shown.) Every alert is `VISIBILITY_PRIVATE` with a
 * public version that says only that there is a new alert (no Circle name),
 * and all of them share one status-bar icon, so a lock screen set to hide
 * sensitive content says nothing about what happened or whose band it was.
 *
 * **Channels belong to the user once created:** an app cannot change a
 * channel's importance or sound afterwards, only a new channel id can. The
 * panic channel is silent on purpose: the wearer pressed it, perhaps with
 * someone nearby, and the phone must not ring or show a heads-up banner.
 * Main thread only ([AlertFormatting]).
 */
class AlertNotifier(context: Context) {

    private val context = context.applicationContext
    private val manager = NotificationManagerCompat.from(this.context)

    /** Creates the channels. Safe to call every time: re-creating changes nothing. */
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannels(
            listOf(
                channel(CHANNEL_PANIC, R.string.notif_channel_panic, NotificationManager.IMPORTANCE_DEFAULT) {
                    setSound(null, null)
                    enableVibration(true)
                    vibrationPattern = PANIC_VIBRATION
                },
                channel(CHANNEL_BATTERY, R.string.notif_channel_battery, NotificationManager.IMPORTANCE_DEFAULT),
                channel(CHANNEL_CHECKIN, R.string.notif_channel_checkin, NotificationManager.IMPORTANCE_LOW),
                channel(CHANNEL_OTHER, R.string.notif_channel_other, NotificationManager.IMPORTANCE_DEFAULT),
                channel(CHANNEL_WATCH, R.string.notif_channel_watch, NotificationManager.IMPORTANCE_LOW) {
                    setShowBadge(false)
                },
                // Batch C1: a primary guardian's panic alarm. The sound is
                // AlarmPlayer's (alarm stream, looping); the channel gives
                // the heads-up and the vibration, which FLAG_INSISTENT repeats.
                channel(CHANNEL_PANIC_ALARM, R.string.notif_channel_panic_alarm, NotificationManager.IMPORTANCE_HIGH) {
                    setSound(null, null)
                    enableVibration(true)
                    vibrationPattern = ALARM_VIBRATION
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            )
        )
    }

    /**
     * Posts [alert]. Does nothing for a tracking update, or when notifications
     * are off. [bandId] is the band it was read from (the watched path, not
     * the payload's own `deviceId`); a tap opens Alert history on it.
     * [wearerName] is the first name of the wearer whose band it is, when
     * [guarded] (another wearer's band); it is in the private text only.
     * A guarded band whose wearer has no name reads "Wearer".
     */
    fun post(
        alert: Alert,
        bandId: String = alert.deviceId,
        wearerName: String? = null,
        guarded: Boolean = wearerName != null,
        silent: Boolean = false
    ) {
        val type = alert.alertType()
        if (type == AlertType.TRACKING_UPDATE) return
        val time = AlertFormatting.formatTimestamp(alert.timestamp)
        val circle = if (guarded) wearerName ?: string(R.string.label_track_wearer_unknown) else null

        val (title, text) = when (type) {
            AlertType.PANIC -> string(R.string.notif_panic_title) to (
                if (circle == null) string(R.string.notif_panic_text, time)
                else string(R.string.notif_panic_text_circle, circle, time)
                )
            AlertType.LOW_BATTERY -> string(R.string.notif_battery_title) to (
                when {
                    circle == null -> alert.battery?.let { string(R.string.notif_battery_text, it.percent) }
                        ?: string(R.string.notif_battery_text_unknown)
                    else -> alert.battery?.let { string(R.string.notif_battery_text_circle, circle, it.percent) }
                        ?: string(R.string.notif_battery_text_unknown_circle, circle)
                }
                )
            AlertType.CHECKIN -> string(R.string.notif_checkin_title) to (
                if (circle == null) string(R.string.notif_checkin_text, time)
                else string(R.string.notif_checkin_text_circle, circle, time)
                )
            else -> string(R.string.notif_other_title) to (
                if (circle == null) string(R.string.notif_other_text, time)
                else string(R.string.notif_other_text_circle, circle, time)
                )
        }

        // A guarded band's panic opens Track on that band (2026-12-12); the
        // own band's, and every other type, Alert history.
        val tap = if (type == AlertType.PANIC && guarded) openPanicOnTrack(bandId, alert.sequenceId) else null
        val notification = alertBuilder(channelFor(type), bandId, tap)
            .setContentTitle(title)
            .setContentText(text)
            .setColor(ContextCompat.getColor(context, AlertFormatting.typeColor(type)))
            .setCategory(
                if (type == AlertType.CHECKIN) NotificationCompat.CATEGORY_STATUS
                else NotificationCompat.CATEGORY_ERROR
            )
            .setWhen(BandStatus.parseIsoUtcMillis(alert.timestamp) ?: System.currentTimeMillis())
            .setShowWhen(true)
            .applyPreOreoSound(type)
            .apply { if (silent) setSilent(true) }
            .build()

        notify(alertTag(bandId), notificationId(alert.sequenceId), notification)
    }

    /**
     * A primary guardian's panic alarm (Batch C1), in place of [post]'s
     * notification for the same panic (same tag and id). High importance,
     * category alarm, ongoing, with **Acknowledge**; a tap opens its Incident
     * view. [insistent] repeats the channel's vibration until it is replaced;
     * false is the 5-minute cap, posted silently after a cancel (a cancel is
     * what reliably ends an insistent vibration).
     *
     * The words are [post]'s: the wearer's first name is in the private text
     * only, and the lock-screen version says "New band alert", with the
     * Acknowledge action, which names nothing.
     */
    fun postPanicAlarm(alert: Alert, bandId: String, wearerName: String?, insistent: Boolean) {
        val tag = alertTag(bandId)
        val id = notificationId(alert.sequenceId)
        val time = AlertFormatting.formatTimestamp(alert.timestamp)
        val who = wearerName ?: string(R.string.label_track_wearer_unknown)
        val acknowledge = acknowledgeAction(bandId, alert.sequenceId)
        val notification = NotificationCompat.Builder(context, CHANNEL_PANIC_ALARM)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(CHANNEL_PANIC_ALARM, acknowledge))
            .setContentTitle(string(R.string.notif_panic_title))
            .setContentText(string(R.string.notif_panic_text_circle, who, time))
            .setColor(ContextCompat.getColor(context, AlertFormatting.typeColor(AlertType.PANIC)))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openPanicOnTrack(bandId, alert.sequenceId))
            .addAction(acknowledge)
            .setWhen(BandStatus.parseIsoUtcMillis(alert.timestamp) ?: System.currentTimeMillis())
            .setShowWhen(true)
            .apply {
                // Below API 26 there is no channel: no vibration (it can need
                // VIBRATE), and the sound is AlarmPlayer's.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) setDefaults(0)
                if (!insistent) setSilent(true)
            }
            .build()
        if (insistent) {
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
        } else {
            manager.cancel(tag, id)
        }
        notify(tag, id, notification)
    }

    /**
     * The alarm is over on this phone: the panic's ordinary notification,
     * posted silently after a cancel, which ends the insistent vibration.
     */
    fun postPanicCalm(alert: Alert, bandId: String, wearerName: String?) {
        manager.cancel(alertTag(bandId), notificationId(alert.sequenceId))
        post(alert, bandId, wearerName, guarded = true, silent = true)
    }

    /** Takes a panic's notification away (the watch stopping: switch off, sign-out). */
    fun cancelAlert(bandId: String, sequenceId: Long) {
        manager.cancel(alertTag(bandId), notificationId(sequenceId))
    }

    /** The alerts beyond the per-emission cap, as one notification per band. */
    fun postSummary(count: Int, deviceId: String) {
        if (count <= 0) return
        val notification = alertBuilder(CHANNEL_OTHER, deviceId)
            .setContentTitle(string(R.string.notif_public_title))
            .setContentText(
                context.resources.getQuantityString(R.plurals.notif_summary_text, count, count)
            )
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        notify(summaryTag(deviceId), SUMMARY_ID, notification)
    }

    /** The watch service's ongoing notification. Tapping it opens Alert notifications, where it is turned off. */
    fun watchNotification(): Notification =
        NotificationCompat.Builder(context, CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(string(R.string.notif_watch_title))
            .setContentText(string(R.string.notif_watch_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openHome(HomeLaunchTarget.ALERT_NOTIFICATIONS, REQUEST_ALERT_NOTIFICATIONS))
            .build()

    /** [tap] replaces the default tap, Alert history on [bandId]. */
    private fun alertBuilder(
        channelId: String,
        bandId: String,
        tap: PendingIntent? = null
    ): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion(channelId))
            .setContentIntent(tap ?: openAlertHistory(bandId))
            .setAutoCancel(true)

    /**
     * What a lock screen hiding sensitive content shows instead: no type, time
     * or battery. The alarm's carries its Acknowledge action, which names
     * nothing, so a guardian can stop it from there where the phone shows it.
     */
    private fun publicVersion(channelId: String, action: NotificationCompat.Action? = null): Notification =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(string(R.string.notif_public_title))
            .setContentText(string(R.string.notif_public_text))
            .apply { if (action != null) addAction(action) }
            .build()

    /**
     * Acknowledge, to [PanicAckReceiver]: a broadcast, not an Activity, so it
     * runs without unlocking the phone (an Activity action would ask for the
     * unlock). Explicit, immutable, one per panic.
     */
    private fun acknowledgeAction(bandId: String, sequenceId: Long): NotificationCompat.Action {
        val intent = PendingIntent.getBroadcast(
            context,
            panicRequestCode(bandId, sequenceId),
            PanicAckReceiver.intent(context, bandId, sequenceId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Action.Builder(
            R.drawable.ic_stat_alert, string(R.string.notif_action_acknowledge), intent
        ).build()
    }

    /**
     * Track on a guarded band's panic, through the Home gate (2026-12-12;
     * the alarm's tap opened the Incident view before). One PendingIntent
     * per panic, shared by its alarm and its ordinary notification, which
     * carry the same band and panic.
     */
    private fun openPanicOnTrack(bandId: String, sequenceId: Long): PendingIntent =
        PendingIntent.getActivity(
            context,
            panicRequestCode(bandId, sequenceId),
            HomeActivity.launchIntent(context, HomeLaunchTarget.TRACK_PANIC, bandId, sequenceId)
                .setAction(ACTION_OPEN_PANIC),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /**
     * Below API 26 there are no channels, so the sound is set per
     * notification. The panic gets none and no vibration either: vibrating
     * there can need the VIBRATE permission, and the app asks for no more
     * permissions than it must.
     */
    private fun NotificationCompat.Builder.applyPreOreoSound(type: AlertType?) = apply {
        // From API 26 the channel decides, and setSilent would also stop the
        // panic channel's vibration.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) return@apply
        when (type) {
            AlertType.PANIC -> setSilent(true)
            AlertType.CHECKIN -> setPriority(NotificationCompat.PRIORITY_LOW)
            else -> setDefaults(NotificationCompat.DEFAULT_SOUND)
        }
    }

    private fun openHome(target: HomeLaunchTarget, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            HomeActivity.launchIntent(context, target),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /**
     * Alert history on [bandId]. One PendingIntent per band: extras do not
     * make two PendingIntents different, so the request code is the band's
     * and the action sets it apart from the watch notification's, or
     * FLAG_UPDATE_CURRENT would point every alert at the last band posted.
     */
    private fun openAlertHistory(bandId: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            alertRequestCode(bandId),
            HomeActivity.launchIntent(context, HomeLaunchTarget.ALERT_HISTORY, bandId)
                .setAction(ACTION_OPEN_ALERT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** Posting without the permission is refused by the system; check rather than let it throw. */
    @SuppressLint("MissingPermission")
    private fun notify(tag: String, id: Int, notification: Notification) {
        if (!manager.areNotificationsEnabled()) return
        try {
            manager.notify(tag, id, notification)
        } catch (e: SecurityException) {
            // Revoked between the check and the post. Nothing to tell anyone.
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private inline fun channel(
        id: String,
        nameRes: Int,
        importance: Int,
        configure: NotificationChannel.() -> Unit = {}
    ): NotificationChannel =
        NotificationChannel(id, string(nameRes), importance).apply(configure)

    private fun string(res: Int, vararg args: Any): String = context.getString(res, *args)

    private fun channelFor(type: AlertType?): String =
        when (type) {
            AlertType.PANIC -> CHANNEL_PANIC
            AlertType.LOW_BATTERY -> CHANNEL_BATTERY
            AlertType.CHECKIN -> CHANNEL_CHECKIN
            else -> CHANNEL_OTHER
        }

    companion object {
        const val CHANNEL_PANIC = "alert_panic"
        const val CHANNEL_BATTERY = "alert_battery"
        const val CHANNEL_CHECKIN = "alert_checkin"
        const val CHANNEL_OTHER = "alert_other"
        const val CHANNEL_WATCH = "alert_watch"
        const val CHANNEL_PANIC_ALARM = "alert_panic_alarm"

        const val TAG_ALERT = "alert"
        const val TAG_SUMMARY = "alert_summary"
        const val SUMMARY_ID = 1

        /** The watch service's notification id (`startForeground`). */
        const val WATCH_ID = 1001

        private const val REQUEST_ALERT_NOTIFICATIONS = 2

        /** Only ever set by this class, on an explicit Intent to the unexported host. */
        const val ACTION_OPEN_ALERT = "com.example.guardband.action.OPEN_ALERT"

        /** A guarded band's panic's tap; apart from [ACTION_OPEN_ALERT], so the two never share a PendingIntent. */
        const val ACTION_OPEN_PANIC = "com.example.guardband.action.OPEN_PANIC"

        /** One panic's tap and Acknowledge request code. */
        fun panicRequestCode(bandId: String, sequenceId: Long): Int = (bandId to sequenceId).hashCode()

        /** The alarm's buzz, repeated by FLAG_INSISTENT until it is replaced. */
        private val ALARM_VIBRATION = longArrayOf(0L, 800L, 400L, 800L, 400L, 800L, 1200L)

        /** A band's tap request code; [ACTION_OPEN_ALERT] keeps it apart from the watch notification's. */
        fun alertRequestCode(bandId: String): Int = bandId.hashCode()

        /** One short buzz. */
        private val PANIC_VIBRATION = longArrayOf(0L, 200L)

        /** One notification per alert; ids repeat only past Int.MAX_VALUE alerts. */
        fun notificationId(sequenceId: Long): Int = (sequenceId % Int.MAX_VALUE).toInt()

        /**
         * Each band's alerts under a tag of their own (2026-12-06): two bands
         * both at sequence 12 must not replace each other's notification. A
         * hash, so the band id itself is never stored with a notification.
         */
        fun alertTag(deviceId: String): String = "${TAG_ALERT}_${bandKey(deviceId)}"

        /** Each band's summary, on the same rule as [alertTag]. */
        fun summaryTag(deviceId: String): String = "${TAG_SUMMARY}_${bandKey(deviceId)}"

        private fun bandKey(deviceId: String): String = Integer.toHexString(deviceId.hashCode())
    }
}
