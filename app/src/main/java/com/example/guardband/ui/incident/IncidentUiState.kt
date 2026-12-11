package com.example.guardband.ui.incident

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.alert.OnIt
import com.example.guardband.ui.alert.PanicChoices
import com.example.guardband.ui.alert.PanicViewer
import com.example.guardband.ui.alert.StatusChoice
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.Elapsed
import com.example.guardband.ui.track.MapLayer

/**
 * Render state for [IncidentFragment]: one panic, the path after it, and the
 * summary under the map.
 *
 * Loading, content and error are told apart by which fields are set, as in
 * [AlertUiState][com.example.guardband.ui.alert.AlertUiState], so a failed
 * refresh keeps the path on screen.
 */
data class IncidentUiState(
    /** True until the first read completes. */
    val isLoading: Boolean = true,

    /** The panic and its tracking updates, once read. */
    val incident: Incident? = null,

    /** The panic's resolution status (Active, Acknowledged, Resolved). */
    val status: AlertStatus = AlertStatus.ACTIVE,

    /**
     * Non-null when there is nothing to show and why: the read failed with
     * nothing on screen, or the panic is no longer in the band's history.
     */
    val errorMessage: String? = null,

    /** The panic point's place name, once the geocoder answers; else coordinates show. */
    val placeName: String? = null,

    /** The base map, Track's own choice ([com.example.guardband.ui.track.MapLayerPrefs]). */
    val layer: MapLayer = MapLayer.AUTO,

    /** The clock at the last read or tick: what "5 min ago" is measured from. */
    val nowMillis: Long = 0L,

    /** This panic's acknowledgements, uid to time (Batch C1). */
    val acks: Map<String, Long> = emptyMap(),

    /** The band's Circle members, for the names in "<name> is on it". */
    val members: List<CircleMember> = emptyList(),

    /** Who is looking: the wearer, a primary or a supporting guardian. */
    val viewer: PanicViewer = PanicViewer.SUPPORTING,

    /** The signed-in account, to tell its own acknowledgement. */
    val myUid: String? = null,

    /** An Acknowledge is being written: the button waits. */
    val isAcknowledging: Boolean = false
) {
    /** The chip: Acknowledged once anyone acknowledged an Active panic. */
    val shownStatus: AlertStatus get() = PanicChoices.shownStatus(status, acks.isNotEmpty())

    /** "<name> is on it", or null while nobody is. */
    val onIt: OnIt? get() = OnIt.of(acks, members)

    /** This account has acknowledged it. */
    val acknowledgedByMe: Boolean get() = myUid != null && myUid in acks

    /** The Acknowledge button: a guardian of the band who has not acknowledged it yet. */
    val showsAcknowledge: Boolean
        get() = incident != null && PanicChoices.canAcknowledge(viewer) && !acknowledgedByMe

    /** The status menu's entries for this viewer. */
    val statusChoices: List<StatusChoice> get() = PanicChoices.choicesFor(viewer)

    /**
     * The one Mark as button under the summary (Stitch track_incident_*,
     * 2026-12-12), or null when there is nothing left for this viewer to
     * mark: Acknowledge for a guardian who is not on it yet; then Resolve
     * for the wearer and a primary guardian; nothing once it is Resolved,
     * or for a supporting guardian who has acknowledged. The status menu
     * (a tap on the chip) still offers every choice the viewer has.
     */
    val primaryAction: StatusChoice?
        get() = when {
            incident == null -> null
            status == AlertStatus.RESOLVED -> null
            showsAcknowledge -> StatusChoice.ACKNOWLEDGE
            StatusChoice.RESOLVE in statusChoices -> StatusChoice.RESOLVE
            else -> null
        }

    /** The band's wearer, for the face at the end of the path; null until the members are read. */
    val wearer: CircleMember? get() = members.firstOrNull { it.role == CircleRole.WEARER }

    /** How long ago the panic was; null before it is read or when its time is unreadable. */
    val panicElapsed: Elapsed? get() = incident?.panic?.let(::elapsedOf)

    /** How many tracking updates followed the panic. */
    val updateCount: Int get() = incident?.trackingUpdates?.size ?: 0

    /** The newest tracking update, or null when none has arrived. */
    val latestUpdate: Alert? get() = incident?.latestUpdate

    /** How long ago [latestUpdate] was. */
    val latestUpdateElapsed: Elapsed? get() = latestUpdate?.let(::elapsedOf)

    /** True once read with no tracking updates: the "none received yet" line shows. */
    val showsNoUpdates: Boolean get() = incident != null && updateCount == 0

    private fun elapsedOf(alert: Alert): Elapsed? =
        BandStatus.parseIsoUtcMillis(alert.timestamp)?.let { BandStatus.elapsedSince(it, nowMillis) }
}

/** One-shot events emitted by [IncidentViewModel]. */
sealed interface IncidentEvent {
    /** Toast text: a refresh failed while the path was on screen. */
    data class ShowMessage(val text: String) : IncidentEvent
}
