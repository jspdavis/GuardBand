package com.example.guardband.ui.alert

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.track.BandStatus
import java.util.TimeZone

/**
 * Render state for [AlertHistoryFragment] and Track's recent-alerts panel
 * ([com.example.guardband.ui.track.RecentAlertsPanel]).
 *
 * Four situations in one class: loading, content, empty and error. They are
 * distinguished by which fields are set rather than by a sealed hierarchy,
 * because the Fragment needs to keep showing the last good list while a
 * refresh fails - a sealed state would have to throw that list away to become
 * an error.
 */
data class AlertUiState(
    /** True until the first read of the history window completes. */
    val isLoading: Boolean = true,

    /**
     * The band's most recent **non-tracking** alert (D2), shown in the latest
     * card. Derived from history, not from `devices/{id}/latest`, which may
     * hold a TRACKING_UPDATE.
     */
    val latest: Alert? = null,

    /**
     * Incident history (FR-08), newest first: tracking updates removed (D1)
     * and unlimited so all historical logs can be viewed seamlessly.
     */
    val history: List<Alert> = emptyList(),

    /**
     * The newest [AlertViewModel.RECENT_ALERTS_LIMIT] entries of [history], for
     * the Track tab's recent-alerts panel. A slice of the same list rather
     * than a second read, so the panel and the history screen can never
     * disagree.
     */
    val recent: List<Alert> = emptyList(),

    /**
     * The band's newest report of **any** type, tracking updates included:
     * `devices/{id}/latest` (since 2026-12-11; it was the newest entry of the
     * raw history window, which no longer holds tracking updates). Null when
     * the band has sent nothing. Not shown by the alert screens; the Device
     * tab reads the band's status and battery from it, so it needs no
     * listener of its own. Kept through a failed read, like the lists, and
     * cleared with them when the read is lost.
     */
    val newestReport: Alert? = null,

    /**
     * Non-null when the last read failed **and** there is nothing on screen to
     * fall back to. Shows the error view and its Retry button.
     *
     * A failure that arrives while content is already displayed does not set
     * this; it goes out as [AlertEvent.ShowMessage] instead, so the user is
     * told the list is stale without losing it.
     */
    val errorMessage: String? = null,

    /**
     * Non-null when the read succeeded but there is nothing to display, and
     * says *why* - the band has sent nothing, the window held only tracking
     * updates, or nothing in it could be read.
     */
    val emptyMessage: String? = null,

    /**
     * Place names found so far, by [AlertPlaces.keyOf] the alert's location.
     * Fills in after the list shows; an alert with no entry yet (or none to
     * be found) shows its coordinates.
     */
    val placeNames: Map<String, String> = emptyMap(),

    /**
     * Resolution statuses observed from `devices/{id}/status`, keyed by sequenceId.
     */
    val statuses: Map<Long, AlertStatus> = emptyMap(),

    /** Each panic's acknowledgements, uid to time (Batch C1, `incidentAcks`). */
    val acks: Map<Long, Map<String, Long>> = emptyMap(),

    /**
     * Who is looking at the band's panics, for the status menu
     * ([PanicChoices]): the wearer, a primary or a supporting guardian.
     */
    val viewer: PanicViewer = PanicViewer.SUPPORTING,

    /**
     * The clock when the list was last read or last ticked
     * ([AlertViewModel.TICK_INTERVAL_MS]): what "5 min ago" and "Today" are
     * measured from, so both move on while the list stays the same.
     */
    val nowMillis: Long = 0L
) {
    /** [alert]'s place name, once known. */
    fun placeNameFor(alert: Alert): String? =
        alert.location?.let { placeNames[AlertPlaces.keyOf(it)] }

    /**
     * A panic's status as the chip shows it: stored, else the alert's own,
     * and Acknowledged once anyone has acknowledged an Active one
     * ([PanicChoices.shownStatus]); null for anything but a panic.
     */
    private fun shownStatusOf(alert: Alert): AlertStatus? =
        if (alert.alertType() == AlertType.PANIC) {
            PanicChoices.shownStatus(
                statuses[alert.sequenceId] ?: alert.status,
                anyAck = acks[alert.sequenceId].orEmpty().isNotEmpty()
            )
        } else {
            null
        }

    /** The status menu's entries for this viewer ([PanicChoices]). */
    val statusChoices: List<StatusChoice> get() = PanicChoices.choicesFor(viewer)

    /** [alerts] as rows, each with its place name if known, how long ago it was, and its status for panics. */
    fun rowsOf(alerts: List<Alert>): List<AlertRow> = alerts.map { alert ->
        val resolvedStatus = shownStatusOf(alert)
        val resolvedAlert = if (resolvedStatus != null && alert.status != resolvedStatus) {
            alert.copy(status = resolvedStatus)
        } else {
            alert
        }
        AlertRow(
            alert = resolvedAlert,
            placeName = placeNameFor(alert),
            elapsed = BandStatus.parseIsoUtcMillis(alert.timestamp)
                ?.let { BandStatus.elapsedSince(it, nowMillis) },
            status = resolvedStatus
        )
    }

    /** [latest] as an [AlertRow], with overlaid resolution status if it is a panic. */
    fun latestRow(): AlertRow? = latest?.let { alert ->
        val resolvedStatus = shownStatusOf(alert)
        val resolvedAlert = if (resolvedStatus != null && alert.status != resolvedStatus) {
            alert.copy(status = resolvedStatus)
        } else {
            alert
        }
        AlertRow(
            alert = resolvedAlert,
            placeName = placeNameFor(alert),
            elapsed = BandStatus.parseIsoUtcMillis(alert.timestamp)
                ?.let { BandStatus.elapsedSince(it, nowMillis) },
            status = resolvedStatus
        )
    }

    /**
     * [history] under a heading for each day, as the Alert history screen
     * lists it; [include] narrows it first (the inbox's filter chips), and a
     * day left with no row gets no heading.
     */
    fun historyItems(
        zone: TimeZone = TimeZone.getDefault(),
        include: (Alert) -> Boolean = { true }
    ): List<AlertListItem> =
        AlertDays.group(rowsOf(history.filter(include)), nowMillis, zone)
}
