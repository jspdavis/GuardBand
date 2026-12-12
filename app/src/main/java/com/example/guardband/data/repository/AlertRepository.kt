package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.CheckIn
import com.example.guardband.data.model.PanicRecords
import com.example.guardband.data.model.StatusRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * One read of the band's history window.
 *
 * [rawCount] and [malformedCount] are carried alongside the alerts so the
 * screen can tell three different silences apart: the band has sent nothing,
 * the window held only entries the alert screens hide (D1), and the window held
 * rows that could not be parsed. Without them an empty list is ambiguous, and
 * a tracking-heavy band would show "no incidents" while working perfectly.
 *
 * @param alerts         parsed alerts, newest first, unfiltered (D1 is applied
 *                       by the ViewModel, not here).
 * @param rawCount       children actually read, before parsing or filtering.
 * @param malformedCount entries skipped because [AlertParser] rejected them.
 */
data class AlertHistory(
    val alerts: List<Alert> = emptyList(),
    val rawCount: Int = 0,
    val malformedCount: Int = 0
)

/**
 * Alerts written by the paired band, read live.
 *
 * Which band is read is the implementation's wiring, never the caller's:
 * [WatchedBandAlertRepository] follows the account's bands through
 * [BandRepository], so pairing changes the band without touching ViewModels.
 *
 * Both flows emit once the first read completes and again on every change.
 * A failed read is emitted as `Result.failure(`[AlertError]`)` rather than
 * being swallowed into null or an empty list, and the flow stays open: the
 * listener is still attached, so a reconnect or a rules fix can make the next
 * emission succeed. Collect them from the main thread (e.g. viewModelScope).
 */
interface AlertRepository {

    /**
     * `/devices/{id}/latest`. Emits null while the device has no alerts.
     *
     * May hold a `TRACKING_UPDATE`, which is why the Alert history screen's
     * latest card is derived from history instead (D2). This is for the Track tab.
     */
    fun observeLatestAlert(): Flow<Result<Alert?>>

    /**
     * `/devices/{id}/history`, newest first (highest sequenceId first).
     *
     * @param limit how many of the most recent raw entries to read, before
     *   tracking updates are dropped (D3). Note this is a window over *raw*
     *   entries, so a band sending frequent tracking updates yields fewer
     *   displayable alerts than [limit] suggests.
     */
    fun observeAlertHistory(limit: Int = DEFAULT_HISTORY_WINDOW): Flow<Result<AlertHistory>>

    /**
     * The alert screens' read (2026-12-11): the newest [limit] **shown**
     * alerts (`PANIC`, `CHECKIN`, `LOW_BATTERY`), newest first, with no
     * tracking update counted against [limit]. Unlike [observeAlertHistory]'s
     * raw window, a panic stays in it however much tracking follows it.
     * [AlertWindow] says how; on Firebase it is one `type` query per shown
     * type, which wants the `.indexOn: "type"` rule on `history`.
     *
     * Fails as [observeAlertHistory] does: one failed query fails the read,
     * and the flow stays open.
     */
    fun observeAlerts(limit: Int = DEFAULT_HISTORY_WINDOW): Flow<Result<AlertHistory>>

    /**
     * The band's newest `PANIC`, or null when it has sent none (2026-12-12,
     * panic auto-navigation). Nothing else is in it: check-ins, low battery,
     * tracking updates and status changes never make it emit a new value.
     * On Firebase it is one `orderByChild("type").equalTo("PANIC")
     * .limitToLast(1)` query, on the `type` index (database-rules.md §16).
     *
     * The default reads it out of [observeAlerts], for the in-memory and
     * test implementations. Fails as [observeAlerts] does, and stays open.
     */
    fun observeLatestPanic(): Flow<Result<Alert?>> =
        observeAlerts(DEFAULT_HISTORY_WINDOW).map { result ->
            result.map { history -> history.alerts.firstOrNull { it.alertType() == AlertType.PANIC } }
        }

    /**
     * The band's newest message **with coordinates**, of any type, tracking
     * updates included, or null when it has never sent one (2026-12-11). Not
     * bound to any window: `latest` when it has a location, otherwise history
     * paged backward [LOCATED_PAGE_SIZE] entries at a time
     * ([LatestLocatedFinder]). Re-emits when `latest` changes. What the Track
     * pin is to stand on (Phase 2); nothing reads it yet.
     */
    fun observeLatestLocated(): Flow<Result<Alert?>>

    /**
     * The wearer's latest check-in (FR-10): the newest `CHECKIN` in the
     * [DEFAULT_HISTORY_WINDOW] history window, or null when the window holds
     * none. Read-only, like everything here: check-ins come from the band.
     *
     * Not `latest`, because every later payload overwrites that node, and not
     * a separate node, because SCHEMA.md has none. The cost is the window: a
     * check-in older than the last [DEFAULT_HISTORY_WINDOW] raw entries reads
     * as null, so "none" means "none recently", not "never".
     */
    fun observeLatestCheckIn(): Flow<Result<CheckIn?>>

    /**
     * An Incident view's read: `/devices/{id}/history` **from** the panic
     * numbered [panicSequenceId] onwards, the oldest [limit] raw entries,
     * tracking updates included, newest first like [observeAlertHistory].
     *
     * Its own read rather than [observeAlertHistory]'s window, because that
     * window is the newest [DEFAULT_HISTORY_WINDOW] entries: a band tracking
     * every few seconds pushes a panic, and the path behind it, out of it
     * within minutes. This one starts at the panic, so the whole path is there
     * however much has been sent since. Nothing it returns reaches a list: the
     * Incident view is its only reader.
     *
     * @param limit how many raw entries to read from the panic on.
     */
    fun observeIncident(
        panicSequenceId: Long,
        limit: Int = INCIDENT_WINDOW
    ): Flow<Result<AlertHistory>>

    /**
     * Alert status (Active, Acknowledged, Resolved) for panic emergencies at `devices/{id}/status`.
     */
    fun observeStatuses(): Flow<Result<Map<Long, AlertStatus>>>

    /** Marks the panic numbered [sequenceId] as [AlertStatus.ACKNOWLEDGED]. */
    suspend fun acknowledge(sequenceId: Long): Result<Unit>

    /** Marks the panic numbered [sequenceId] as [AlertStatus.RESOLVED]. */
    suspend fun resolve(sequenceId: Long): Result<Unit>

    /**
     * Updates the resolution status of the panic numbered [sequenceId]. Since
     * Batch C1 the record also carries `by`, the session's uid, so a phone can
     * tell whose Resolved it is.
     */
    suspend fun updateStatus(sequenceId: Long, status: AlertStatus): Result<Unit>

    /**
     * Each panic's status with its writer, and the guardians'
     * acknowledgements (Batch C1). A failed acknowledgements read is not a
     * failure here: it reads as none, so the statuses still arrive (and so an
     * older ruleset without `incidentAcks` costs only the "on it" line).
     *
     * The default serves implementations with no acknowledgements: the
     * statuses, with no writer.
     */
    fun observePanicRecords(): Flow<Result<PanicRecords>> =
        observeStatuses().map { result ->
            result.map { statuses ->
                PanicRecords(statuses = statuses.mapValues { (_, status) -> StatusRecord(status) })
            }
        }

    /**
     * Writes the session's acknowledgement of the panic numbered
     * [sequenceId]: `incidentAcks/{band}/{seq}/{uid} = { at }`. Only a
     * guardian of the band may (the wearer is refused by the rules).
     */
    suspend fun acknowledgePanic(sequenceId: Long): Result<Unit> =
        Result.failure(AlertError.PermissionDenied)

    companion object {
        /**
         * D3's window: raw entries for [observeAlertHistory], shown alerts
         * for [observeAlerts].
         */
        const val DEFAULT_HISTORY_WINDOW = 100

        /** How many entries each backward page of [observeLatestLocated] reads. */
        const val LOCATED_PAGE_SIZE = 25

        /** Unlimited history read window for viewing full logs. */
        const val UNLIMITED_HISTORY_WINDOW = Int.MAX_VALUE

        /**
         * How many raw entries an Incident view reads from its panic on: 30
         * minutes of the mock sender's 5 s walk is 360, FR-09's real 60 s
         * tracking is 30, and the rest is room for other alerts in between.
         * About 80 KB at most.
         */
        const val INCIDENT_WINDOW = 400
    }
}
