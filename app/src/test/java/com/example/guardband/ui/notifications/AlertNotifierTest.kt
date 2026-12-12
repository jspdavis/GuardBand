package com.example.guardband.ui.notifications

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.home.HomeActivity
import com.example.guardband.ui.home.HomeLaunchTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * What the notifications say and how loud they are: the channels, the
 * lock-screen rule (a public version with nothing in it), no photo, no
 * coordinates, and a tap that goes to the Home host.
 */
@RunWith(RobolectricTestRunner::class)
class AlertNotifierTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val system = context.getSystemService(NotificationManager::class.java)
    private val notifier = AlertNotifier(context)

    @Before
    fun createChannels() {
        notifier.ensureChannels()
    }

    private fun alert(
        type: AlertType,
        seq: Long = 7,
        battery: Alert.Battery? = Alert.Battery(percent = 18, isCharging = false)
    ) = Alert(
        schemaVersion = "1.0",
        deviceId = "guardband-001",
        type = type.name,
        timestamp = "2026-10-19T13:05:00Z",
        location = Alert.Location(lat = 10.31570, lng = 123.88540, accuracyMeters = 8.0),
        battery = battery,
        sequenceId = seq
    )

    private fun posted(seq: Long = 7, deviceId: String = "guardband-001"): Notification =
        checkNotNull(
            shadowOf(system).getNotification(AlertNotifier.alertTag(deviceId), AlertNotifier.notificationId(seq))
        )

    private fun Notification.words(): String =
        listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .joinToString(" ") { extras.getCharSequence(it)?.toString().orEmpty() }

    // ── Channels ──────────────────────────────────────────────────────────────

    @Test
    fun `the five channels exist with their importance`() {
        val expected = mapOf(
            AlertNotifier.CHANNEL_PANIC to NotificationManager.IMPORTANCE_DEFAULT,
            AlertNotifier.CHANNEL_BATTERY to NotificationManager.IMPORTANCE_DEFAULT,
            AlertNotifier.CHANNEL_CHECKIN to NotificationManager.IMPORTANCE_LOW,
            AlertNotifier.CHANNEL_OTHER to NotificationManager.IMPORTANCE_DEFAULT,
            AlertNotifier.CHANNEL_WATCH to NotificationManager.IMPORTANCE_LOW
        )
        expected.forEach { (id, importance) ->
            val channel = assertNotNullChannel(id)
            assertEquals(id, importance, channel.importance)
        }
    }

    /** Discretion: the wearer may be next to the person they are afraid of. */
    @Test
    fun `the panic channel makes no sound and does not pop up`() {
        val panic = assertNotNullChannel(AlertNotifier.CHANNEL_PANIC)

        assertNull(panic.sound)
        assertTrue(panic.importance < NotificationManager.IMPORTANCE_HIGH)
        assertTrue(panic.shouldVibrate())
    }

    private fun assertNotNullChannel(id: String) =
        checkNotNull(system.getNotificationChannel(id)) { "missing channel $id" }

    // ── Content ───────────────────────────────────────────────────────────────

    @Test
    fun `each type goes to its own channel with its own title`() {
        val cases = mapOf(
            AlertType.PANIC to (AlertNotifier.CHANNEL_PANIC to "Panic alert sent"),
            AlertType.LOW_BATTERY to (AlertNotifier.CHANNEL_BATTERY to "Band battery low"),
            AlertType.CHECKIN to (AlertNotifier.CHANNEL_CHECKIN to "Check-in received")
        )
        cases.entries.forEachIndexed { i, (type, expected) ->
            notifier.post(alert(type, seq = i + 1L))
            val n = posted(i + 1L)
            assertEquals(expected.first, n.channelId)
            assertEquals(expected.second, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        }
    }

    @Test
    fun `an unknown type is posted as a new band alert`() {
        notifier.post(alert(AlertType.PANIC).copy(type = "FALL_DETECTED"))

        assertEquals(AlertNotifier.CHANNEL_OTHER, posted().channelId)
        assertEquals("New band alert", posted().extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test
    fun `a tracking update is never posted`() {
        notifier.post(alert(AlertType.TRACKING_UPDATE))

        assertTrue(shadowOf(system).allNotifications.isEmpty())
    }

    @Test
    fun `low battery says the percent, or that it is low when the percent is missing`() {
        notifier.post(alert(AlertType.LOW_BATTERY, seq = 1))
        notifier.post(alert(AlertType.LOW_BATTERY, seq = 2, battery = null))

        assertTrue(posted(1).words().contains("18%"))
        assertTrue(posted(2).words().contains("battery is low"))
    }

    @Test
    fun `no notification carries the band's coordinates`() {
        AlertType.entries.filter { it != AlertType.TRACKING_UPDATE }.forEachIndexed { i, type ->
            notifier.post(alert(type, seq = i + 1L))
            val words = posted(i + 1L).words()
            assertFalse(words, words.contains("10.31"))
            assertFalse(words, words.contains("123.88"))
        }
    }

    // ── Lock screen ───────────────────────────────────────────────────────────

    @Test
    fun `every alert is private, with a public version that says nothing`() {
        AlertType.entries.filter { it != AlertType.TRACKING_UPDATE }.forEachIndexed { i, type ->
            notifier.post(alert(type, seq = i + 1L))
            val n = posted(i + 1L)

            assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
            val public = checkNotNull(n.publicVersion)
            assertEquals("GuardBand New band alert. Unlock to see it.", public.words())
        }
    }

    // ── Another wearer's band (2026-12-06; their first name since 2026-12-10) ─────────────────────────────────

    @Test
    fun `a guarded band's alert names its wearer in the private text only`() {
        AlertType.entries.filter { it != AlertType.TRACKING_UPDATE }.forEachIndexed { i, type ->
            notifier.post(alert(type, seq = i + 1L).copy(deviceId = "band-ana"), wearerName = "Ana")
            val n = posted(i + 1L, deviceId = "band-ana")

            assertTrue(n.words(), n.words().contains("Ana"))
            assertFalse(n.words(), n.words().contains("Your band"))
            val public = checkNotNull(n.publicVersion).words()
            assertFalse(public, public.contains("Ana"))
            assertEquals("GuardBand New band alert. Unlock to see it.", public)
        }
    }

    @Test
    fun `a guarded band whose wearer has no name says Wearer, never Your band`() {
        notifier.post(alert(AlertType.LOW_BATTERY, seq = 5).copy(deviceId = "band-ana"), wearerName = null, guarded = true)
        val n = posted(5, deviceId = "band-ana")

        assertTrue(n.words(), n.words().contains("Wearer's band"))
        assertFalse(n.words(), n.words().contains("Your band"))
    }

    @Test
    fun `two bands at the same sequence keep both notifications`() {
        notifier.post(alert(AlertType.PANIC, seq = 12))
        notifier.post(alert(AlertType.CHECKIN, seq = 12).copy(deviceId = "band-ana"), wearerName = "Ana")

        assertEquals(2, shadowOf(system).allNotifications.size)
        assertEquals(AlertNotifier.CHANNEL_PANIC, posted(12).channelId)
        assertEquals(AlertNotifier.CHANNEL_CHECKIN, posted(12, deviceId = "band-ana").channelId)
    }

    @Test
    fun `no tag carries the band id`() {
        assertFalse(AlertNotifier.alertTag("band-ana").contains("band-ana"))
        assertFalse(AlertNotifier.summaryTag("band-ana").contains("band-ana"))
    }

    @Test
    fun `no notification shows a photo or a type symbol`() {
        notifier.post(alert(AlertType.PANIC))
        val n = posted()

        assertNull(n.getLargeIcon())
        assertEquals(n.smallIcon.resId, checkNotNull(n.publicVersion).smallIcon.resId)
        assertEquals(com.example.guardband.R.drawable.ic_stat_alert, n.smallIcon.resId)
    }

    // ── Tap ───────────────────────────────────────────────────────────────────

    @Test
    fun `a tap opens the home host through an immutable intent`() {
        notifier.post(alert(AlertType.PANIC))
        val intent = checkNotNull(posted().contentIntent)
        val shadow = shadowOf(intent)

        assertTrue(shadow.isActivity)
        assertEquals(HomeActivity::class.java.name, shadow.savedIntent.component?.className)
        assertTrue(shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertTrue(posted().flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    private fun Notification.tapBand(): String? =
        shadowOf(checkNotNull(contentIntent)).savedIntent.getStringExtra(HomeActivity.EXTRA_LAUNCH_BAND)

    /** 2026-12-06: Alert history opens on the band that alerted, not Track's last one. */
    @Test
    fun `a tap carries the band the alert was read from`() {
        notifier.post(alert(AlertType.PANIC).copy(deviceId = "spoofed"), bandId = "band-ana", wearerName = "Ana")

        assertEquals("band-ana", posted(deviceId = "band-ana").tapBand())
    }

    @Test
    fun `two bands' alerts open their own band`() {
        notifier.post(alert(AlertType.PANIC, seq = 1))
        notifier.post(alert(AlertType.PANIC, seq = 2), bandId = "band-ana", wearerName = "Ana")

        val own = posted(1)
        val ana = posted(2, deviceId = "band-ana")
        assertEquals("guardband-001", own.tapBand())
        assertEquals("band-ana", ana.tapBand())
        assertTrue(own.contentIntent != ana.contentIntent)
        assertTrue(shadowOf(ana.contentIntent).flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    private fun Notification.tapTarget(): String? =
        shadowOf(checkNotNull(contentIntent)).savedIntent.getStringExtra(HomeActivity.EXTRA_LAUNCH_TARGET)

    private fun Notification.tapSequence(): Long =
        shadowOf(checkNotNull(contentIntent)).savedIntent.getLongExtra(HomeActivity.EXTRA_LAUNCH_SEQUENCE, -1L)

    /** 2026-12-12: a guarded band's panic opens Track on that band, with the panic. */
    @Test
    fun `a guarded band's panic opens Track on its band and panic`() {
        notifier.post(alert(AlertType.PANIC, seq = 12), bandId = "band-ana", wearerName = "Ana")

        val n = posted(12, deviceId = "band-ana")
        assertEquals(HomeLaunchTarget.TRACK_PANIC.name, n.tapTarget())
        assertEquals("band-ana", n.tapBand())
        assertEquals(12L, n.tapSequence())
        assertTrue(shadowOf(n.contentIntent).flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    @Test
    fun `a panic alarm's tap opens Track on its band and panic`() {
        notifier.postPanicAlarm(alert(AlertType.PANIC, seq = 12), "band-ana", "Ana", insistent = true)

        val n = posted(12, deviceId = "band-ana")
        assertEquals(HomeLaunchTarget.TRACK_PANIC.name, n.tapTarget())
        assertEquals("band-ana", n.tapBand())
        assertEquals(12L, n.tapSequence())
    }

    @Test
    fun `the own band's panic and a guarded band's check-in still open alert history`() {
        notifier.post(alert(AlertType.PANIC, seq = 1))
        notifier.post(alert(AlertType.CHECKIN, seq = 2), bandId = "band-ana", wearerName = "Ana")

        assertEquals(HomeLaunchTarget.ALERT_HISTORY.name, posted(1).tapTarget())
        assertEquals(HomeLaunchTarget.ALERT_HISTORY.name, posted(2, deviceId = "band-ana").tapTarget())
    }

    @Test
    fun `two panics of one band open their own panic`() {
        notifier.post(alert(AlertType.PANIC, seq = 3), bandId = "band-ana", wearerName = "Ana")
        notifier.post(alert(AlertType.PANIC, seq = 4), bandId = "band-ana", wearerName = "Ana")

        assertEquals(3L, posted(3, deviceId = "band-ana").tapSequence())
        assertEquals(4L, posted(4, deviceId = "band-ana").tapSequence())
    }

    @Test
    fun `a summary opens its own band`() {
        notifier.postSummary(2, "band-ana")

        val n = checkNotNull(
            shadowOf(system).getNotification(AlertNotifier.summaryTag("band-ana"), AlertNotifier.SUMMARY_ID)
        )
        assertEquals("band-ana", n.tapBand())
    }

    @Test
    fun `the watch notification's tap is not an alert's`() {
        notifier.post(alert(AlertType.PANIC))
        val watch = checkNotNull(notifier.watchNotification().contentIntent)

        assertTrue(watch != posted().contentIntent)
        assertNull(shadowOf(watch).savedIntent.getStringExtra(HomeActivity.EXTRA_LAUNCH_BAND))
    }

    @Test
    fun `the band id is never in the words`() {
        notifier.post(alert(AlertType.PANIC), bandId = "band-ana", wearerName = "Ana")
        val n = posted(deviceId = "band-ana")

        assertFalse(n.words().contains("band-ana"))
        assertFalse(checkNotNull(n.publicVersion).words().contains("band-ana"))
    }

    // ── Summary and watch ─────────────────────────────────────────────────────

    @Test
    fun `the summary counts the rest`() {
        notifier.postSummary(2, "guardband-001")

        val n = checkNotNull(
            shadowOf(system).getNotification(AlertNotifier.summaryTag("guardband-001"), AlertNotifier.SUMMARY_ID)
        )
        assertEquals("GuardBand 2 more band alerts.", n.words())
        assertNotNull(n.publicVersion)
    }

    @Test
    fun `no summary for zero`() {
        notifier.postSummary(0, "guardband-001")

        assertTrue(shadowOf(system).allNotifications.isEmpty())
    }

    @Test
    fun `the watch notification is ongoing and quiet`() {
        val n = notifier.watchNotification()

        assertEquals(AlertNotifier.CHANNEL_WATCH, n.channelId)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("GuardBand Watching for band alerts", n.words())
    }

    @Test
    fun `nothing is posted while the phone blocks the app's notifications`() {
        shadowOf(system).setNotificationsEnabled(false)

        notifier.post(alert(AlertType.PANIC))

        assertTrue(shadowOf(system).allNotifications.isEmpty())
    }
}
