package com.example.guardband.ui.notifications

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.model.Circle
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.ui.track.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch

/**
 * The opt-in watch: keeps the history listener of every band the account can
 * open on Track (its own, and each guarded Circle's) alive while the app is in
 * the background or the phone is asleep, and posts each new alert through
 * [AlertNotifier]. A foreground service, because on the Spark plan there is
 * no server to push from; see `docs/notifications.md`.
 *
 * Started only from foreground code ([AlertWatch.start]): the Settings
 * switch, and the Home host once its gate opens. Stopped by the switch and by
 * every sign-out ([com.example.guardband.ui.auth.LoginNavigation]). There is no
 * boot receiver, so after a restart it waits for the app to be opened; that
 * keeps `RECEIVE_BOOT_COMPLETED` out of the manifest.
 *
 * It subscribes with [AlertRepository.DEFAULT_HISTORY_WINDOW], the alert
 * screens' own window, so while both run the SDK serves them from one
 * listen. Logs state changes only, never an alert, a uid or a coordinate.
 */
class AlertWatchService : Service() {

    private var scope: CoroutineScope? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = AlertNotificationPrefs.from(this)
        if (!AlertWatch.shouldRun(
                enabled = prefs.watchEnabled,
                signedIn = RepositoryProvider.authRepository.isLoggedIn(),
                notificationsAllowed = NotificationManagerCompat.from(this).areNotificationsEnabled()
            )
        ) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notifier = AlertNotifier(this).apply { ensureChannels() }
        try {
            ServiceCompat.startForeground(
                this,
                AlertNotifier.WATCH_ID,
                notifier.watchNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
            )
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (API 31+): a restart
            // the system would not let run in the foreground. Wait for the app.
            Log.w(TAG, "Alert watch could not start in the foreground")
            stopSelf()
            return START_NOT_STICKY
        }

        if (scope == null) {
            Log.i(TAG, "Alert watch started")
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                watch(it, prefs, notifier)
            }
        }
        return START_STICKY
    }

    /**
     * Follows **every band the account can open on Track** (2026-12-06,
     * [AlertWatchTargets]): its own, and the band of each Circle it guards.
     * One history listener per band, each with its own high-water mark; a
     * change of the list (a Circle joined or left, a band paired) restarts
     * them all, which the marks make harmless. Nothing to watch posts nothing.
     *
     * A failed Circles read keeps the last list read (`scan`), so a dropped
     * connection does not stop the guarded bands' listeners; the bands' own
     * reads then fail and recover on their own.
     */
    private fun watch(scope: CoroutineScope, prefs: AlertNotificationPrefs, notifier: AlertNotifier) {
        scope.launch {
            val myUid = RepositoryProvider.authRepository.currentUser()?.id
            val circles = RepositoryProvider.circleRepository.observeMyCircles()
                .scan(emptyList<Circle>()) { last, result -> result.getOrNull() ?: last }
            combine(
                RepositoryProvider.bandRepository.observeBands().map(BandSelection::ownBandOf),
                circles
            ) { own, list -> AlertWatchTargets.of(own, list, myUid) }
                .distinctUntilChanged()
                .collectLatest { targets ->
                    coroutineScope {
                        targets.forEach { target -> launch { watchBand(target, prefs, notifier) } }
                    }
                }
        }
    }

    private suspend fun watchBand(target: AlertWatchTarget, prefs: AlertNotificationPrefs, notifier: AlertNotifier) {
        val deviceId = target.deviceId
        var firstSinceStart = true
        RepositoryProvider.alertRepositoryFor(deviceId)
            .observeAlertHistory(AlertRepository.DEFAULT_HISTORY_WINDOW)
            .collect { emission ->
                val mark = prefs.lastNotifiedSequenceId(deviceId)
                val plan = AlertNotificationDecider.decide(
                    mark, emission, firstSinceStart, Clock.SYSTEM.nowMillis()
                )
                if (emission.isSuccess) firstSinceStart = false

                plan.toPost.forEach { notifier.post(it, deviceId, target.wearerName, target.guarded) }
                notifier.postSummary(plan.summaryCount, deviceId)
                val newMark = plan.newMark
                if (newMark != null && newMark != mark) {
                    prefs.setLastNotifiedSequenceId(deviceId, newMark)
                }
            }
    }

    override fun onDestroy() {
        if (scope != null) Log.i(TAG, "Alert watch stopped")
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AlertWatch"
    }
}
