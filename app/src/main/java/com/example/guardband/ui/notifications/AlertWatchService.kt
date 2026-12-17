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
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.PanicRecords
import com.example.guardband.data.repository.AlertHistory
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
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

    /** The panic alarm's sound, shared by every band (Batch C1). */
    private var player: AlarmPlayer? = null

    /** Each guarded band's alarm state, kept across a restart of its listeners. */
    private val alarms = mutableMapOf<String, BandAlarm>()

    /** The bands with a panic ringing right now: the sound plays while there is one. */
    private val soundingBands = mutableSetOf<String>()

    private val signals = PanicAlarmSignals.shared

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
            player = AlarmPlayer(this)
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
                .stateIn(this, SharingStarted.Eagerly, emptyList())
            combine(
                RepositoryProvider.bandRepository.observeBands().map(BandSelection::ownBandOf),
                circles
            ) { own, list -> AlertWatchTargets.of(own, list, myUid) }
                .distinctUntilChanged()
                .collectLatest { targets ->
                    // A band no longer watched (left, removed, Circle gone)
                    // stops ringing; the others keep their alarm state.
                    val guarded = targets.filter { it.guarded }.map { it.deviceId }.toSet()
                    (alarms.keys - guarded).forEach { band -> alarms.remove(band)?.stopAll(cancel = false) }
                    coroutineScope {
                        targets.forEach { target ->
                            val alarm = if (target.guarded) {
                                alarms.getOrPut(target.deviceId) { BandAlarm(target, notifier, circles, myUid) }
                                    .also { launch { it.run() } }
                            } else {
                                null
                            }
                            launch { watchBand(target, prefs, notifier, alarm) }
                        }
                    }
                }
        }
    }

    /**
     * [alarm] is the band's panic alarm when it is a guarded band: a new
     * panic goes to it instead of [AlertNotifier.post], and it decides between
     * the alarm and the normal notification. The wearer's own band, and every
     * other alert type, post as before.
     */
    private suspend fun watchBand(
        target: AlertWatchTarget,
        prefs: AlertNotificationPrefs,
        notifier: AlertNotifier,
        alarm: BandAlarm?
    ) {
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
                // Before a new panic is tracked, so one already cancelled
                // on the band (its CHECKIN in the same window) never rings.
                emission.getOrNull()?.let { alarm?.onHistory(it) }

                plan.toPost.forEach { alert ->
                    if (alarm != null && alert.alertType() == AlertType.PANIC) alarm.track(alert)
                    else notifier.post(alert, deviceId, target.wearerName, target.guarded)
                }
                notifier.postSummary(plan.summaryCount, deviceId)
                val newMark = plan.newMark
                if (newMark != null && newMark != mark) {
                    prefs.setLastNotifiedSequenceId(deviceId, newMark)
                }
            }
    }

    private fun setSounding(bandId: String, sounding: Boolean) {
        if (sounding) soundingBands += bandId else soundingBands -= bandId
        if (soundingBands.isEmpty()) player?.stop() else player?.play()
    }

    /**
     * One guarded band's panic alarm (Batch C1): the panics this run posted,
     * each re-decided ([PanicAlertDecider]) whenever the band's statuses or
     * acknowledgements, the Circle (who is primary), what this phone opened or
     * acknowledged, the band's newest CHECKIN (the wearer's cancel,
     * 2026-12-17: [onHistory], from [watchBand]'s history listener, so no
     * listener of its own), or the clock changes, and applied by
     * [PanicAlarmReconciler]. The Circle is the one whose `bandId` is this
     * band (its id, since one Circle per band). Main thread only.
     */
    private inner class BandAlarm(
        private val target: AlertWatchTarget,
        private val notifier: AlertNotifier,
        private val circles: StateFlow<List<Circle>>,
        private val myUid: String?
    ) {
        private val bandId = target.deviceId
        private var tracked = mapOf<Long, TrackedPanic>()
        private var records = PanicRecords()
        private val tracking = MutableStateFlow(false)

        /** The newest CHECKIN in the band's history window; a later one than a panic cancels it. */
        private var newestCheckIn: Long? = null

        /** Listens while the band is watched; the state above outlives a restart. */
        suspend fun run() = coroutineScope {
            launch {
                RepositoryProvider.alertRepositoryFor(bandId).observePanicRecords().collect { result ->
                    result.getOrNull()?.let { records = it; reconcile() }
                }
            }
            launch { circles.collect { reconcile() } }
            launch { signals.opened.collect { reconcile() } }
            launch { signals.acknowledged.collect { reconcile() } }
            // The cap and the 30-minute end need time to pass, so tick, but
            // only while something is tracked.
            launch {
                tracking.collectLatest { active ->
                    while (active) {
                        delay(TICK_MS)
                        reconcile()
                    }
                }
            }
        }

        /**
         * A successful read of the band's history window. Read from this
         * window alone, never kept from an earlier one, so a band whose
         * history restarts at 1 does not cancel its new panics.
         */
        fun onHistory(history: AlertHistory) {
            val newest = PanicAlertDecider.newestCheckIn(history.alerts)
            if (newest == newestCheckIn) return
            newestCheckIn = newest
            if (tracked.isNotEmpty()) reconcile()
        }

        fun track(alert: Alert) {
            if (alert.sequenceId in tracked) return
            tracked = tracked + (alert.sequenceId to TrackedPanic(alert, Clock.SYSTEM.nowMillis()))
            reconcile()
        }

        private fun reconcile() {
            val now = Clock.SYSTEM.nowMillis()
            val circle = circles.value.firstOrNull { it.bandId == bandId || it.id == bandId }
            val primaries = circle?.primaryUids.orEmpty()
            val opened = signals.opened.value
            val acknowledged = signals.acknowledged.value
            val levels = tracked.mapValues { (seq, panic) ->
                val sent = BandStatus.parseIsoUtcMillis(panic.alert.timestamp) ?: panic.firstSeenMs
                PanicAlertDecider.decide(
                    PanicAlertDecider.factsFor(
                        sequenceId = seq,
                        records = records,
                        myUid = myUid,
                        ownerUid = circle?.ownerUid,
                        primaryUids = primaries,
                        opened = PanicKey(bandId, seq) in opened,
                        ackedHere = PanicKey(bandId, seq) in acknowledged,
                        panicAgeMs = now - sent,
                        newestCheckInSequenceId = newestCheckIn
                    )
                )
            }
            val step = PanicAlarmReconciler.step(tracked, levels, now)
            tracked = step.tracked
            tracking.value = tracked.isNotEmpty()
            step.actions.forEach { action ->
                when (action) {
                    is PanicAlarmAction.PostNormal ->
                        notifier.post(action.alert, bandId, target.wearerName, guarded = true)
                    is PanicAlarmAction.PostAlarm ->
                        notifier.postPanicAlarm(action.alert, bandId, target.wearerName, action.insistent)
                    is PanicAlarmAction.PostCalm ->
                        notifier.postPanicCalm(action.alert, bandId, target.wearerName)
                }
            }
            setSounding(bandId, step.sounding)
        }

        /**
         * The band is no longer watched ([cancel] false: its ringing panics
         * calm down) or the watch is stopping ([cancel] true: they go, as
         * after a sign-out nothing about a band should stay on screen).
         */
        fun stopAll(cancel: Boolean) {
            tracked.values
                .filter { it.phase == PanicPhase.RINGING || it.phase == PanicPhase.RINGING_CAPPED }
                .forEach { panic ->
                    if (cancel) notifier.cancelAlert(bandId, panic.alert.sequenceId)
                    else notifier.postPanicCalm(panic.alert, bandId, target.wearerName)
                }
            tracked = emptyMap()
            tracking.value = false
            setSounding(bandId, false)
        }
    }

    override fun onDestroy() {
        if (scope != null) Log.i(TAG, "Alert watch stopped")
        alarms.values.forEach { it.stopAll(cancel = true) }
        alarms.clear()
        player?.stop()
        player = null
        signals.clear()
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AlertWatch"

        /** How often a tracked panic is re-decided for the cap and the 30-minute end. */
        const val TICK_MS = 10_000L
    }
}
