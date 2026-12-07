package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole

/**
 * Render state for [TrackFragment].
 *
 * Four situations in one class - loading, a fix, no fix, and error -
 * distinguished by which fields are set rather than by a sealed hierarchy, for
 * the same reason [AlertUiState][com.example.guardband.ui.alert.AlertUiState]
 * does it: the screen keeps showing the last known position while a later read
 * fails, and a sealed state would have to throw that position away to become
 * an error.
 */
data class TrackUiState(
    /** True until the first read of `devices/{id}/latest` completes. */
    val isLoading: Boolean = true,

    /**
     * True once the band has been seen reporting at all. False means the
     * device has never written `latest` - which is a different thing from
     * having reported without a GPS fix, and reads differently on screen.
     */
    val hasReported: Boolean = false,

    /**
     * Last **known** position, retained across reports that carry none (D3).
     * Null until the band has ever sent a fix.
     */
    val location: Alert.Location? = null,

    /** Last known battery reading, retained on the same rule as [location]. */
    val battery: Alert.Battery? = null,

    /**
     * Whether the band reported recently enough to count as online
     * ([BandStatus.ONLINE_THRESHOLD_MS]). Recomputed on a timer as well as on
     * each report, because going quiet produces no new data to react to.
     */
    val isOnline: Boolean = false,

    /** How long ago the band last reported, for the "last seen" line. */
    val elapsed: Elapsed? = null,

    /**
     * Non-null when the last read failed **and** there is no position on screen
     * to fall back to. A failure that arrives while a position is displayed
     * goes out as [TrackEvent.ShowMessage] instead, so the user is told it is
     * stale without losing it.
     */
    val errorMessage: String? = null,

    /**
     * The signal stub over the map (2026-12-07): the band's latest check-in
     * or alert, from the list the alert screens read. It replaced the status
     * card and the check-in pill.
     */
    val signal: TrackSignal = TrackSignal.Loading,

    /**
     * The signal the stub's tap put on the map, or null. While set, the
     * band's face is drawn at its place even with no panic or tracking
     * session ([mapLocation]): the user asked to see where it was sent. It
     * goes when a newer signal arrives, the band changes, or Track is left.
     */
    val focusedSignal: Alert? = null,

    /**
     * A check-in shown on the map **without a tap** (2026-12-07), or null:
     * the band's latest signal, when it is a `CHECKIN` with a location under
     * [TrackViewModel.ACTIVE_WINDOW_MS] old. The face alone, at its place,
     * like [focusedSignal]. It goes after 30 minutes (on the ticker), when a
     * newer alert arrives, when the band changes or when Track is left, and
     * does not come back for that check-in; the stub's tap still shows it.
     * A low-battery alert is never shown this way, only on a tap.
     */
    val checkInOnMap: Alert? = null,

    /**
     * The selected base map (D7), kept here so it survives a theme change: the
     * Fragment is recreated on a theme switch and re-applies it. The ViewModel
     * starts it from [MapLayerPrefs], so it also survives the app closing;
     * [MapLayer.AUTO] is a fresh install's. Street, Satellite, Outdoor, and
     * Topo have no dark variant, so they draw the same in either mode.
     */
    val selectedLayer: MapLayer = MapLayer.AUTO,

    /**
     * What the band's marker shows: a photo link and the initials it falls
     * back on. Set once, from the session ([TrackViewModel]'s `markerFace`),
     * and carried unchanged through every position update, so the marker is
     * drawn again only if the face itself changes.
     */
    val markerFace: BandMarkerFace = BandMarkerFace(photoUrl = null, initials = ""),

    /**
     * Recent alerts as small pins where they happened, newest first, chosen
     * by [AlertPinSelector] from the same list as the recent-alerts sheet.
     * Drawn under the band's face marker.
     */
    val alertPins: List<AlertPin> = emptyList(),

    /**
     * The small label open over a tapped pin ("Panic, 5 min ago"), or null
     * when none is. Always one of [alertPins]: a pin that drops out closes
     * its label.
     */
    val pinLabel: AlertPinLabel? = null,

    /**
     * The panic the band's bubble offers as "View incident", or null when it
     * offers none. Set while the band's latest **non-tracking** alert (D2's
     * latest, the one Alert history's card shows) is a panic: it stays through
     * the tracking updates that follow it, and goes when a check-in or a
     * low-battery alert arrives. The way to a panic whose pin the face hides.
     */
    val bandPanic: Alert? = null,

    // ── Which band, and whose (2026-12-06, docs/circles.md) ─────────────────

    /** What Track can show: the own band, then each Circle guarded ([TrackViews]). */
    val views: List<TrackView> = emptyList(),

    /** True until the account's band and Circles have both been read once. */
    val isViewsLoading: Boolean = false,

    /** True once [views] has been worked out at least once, so "no band" can be told apart from "not read yet". */
    val viewsResolved: Boolean = false,

    /** The view on screen, or null when there is none ([WearerStatus.NO_BAND]). */
    val selectedView: TrackView? = null,

    /**
     * Every Circle the account owns ([TrackViews.ownedCirclesOf]). They all
     * share the account's own band; the first is the one whose members the
     * own view lists.
     */
    val ownedCircles: List<Circle> = emptyList(),

    /** Members of the Circle behind [selectedView] (see [membersCircleId]). */
    val circleMembers: List<CircleMember> = emptyList(),

    /** Non-null when reading the Circles failed; the last list read stays. */
    val circlesError: String? = null,

    /** Non-null when reading the members failed (removed from the Circle, or offline). */
    val circleMembersError: String? = null,

    /**
     * The band is tracking: `latest` is a `TRACKING_UPDATE` under
     * [TrackViewModel.ACTIVE_WINDOW_MS] old. Recomputed on the ticker.
     */
    val trackingActive: Boolean = false,

    /** [bandPanic] is under [TrackViewModel.ACTIVE_WINDOW_MS] old. Recomputed on the ticker. */
    val panicActive: Boolean = false,

    /**
     * The account's emergency contacts have loaded, and there are none. A
     * failed read is not "none" ([TrackViewModel.onContactsChanged]).
     */
    val contactsMissing: Boolean = false,

    /** The contact prompt was dismissed for this account on this phone ([ContactPromptPrefs]). */
    val contactPromptDismissed: Boolean = false
) {
    /**
     * "Add an emergency contact" (2026-12-06): on the account's own band
     * only, since only a wearer's band texts anyone, while it has no
     * contacts, until dismissed (a dismissal lasts until the account has a
     * contact again). A nudge, never a gate.
     */
    val showContactPrompt: Boolean
        get() = selectedView is TrackView.Own && contactsMissing && !contactPromptDismissed

    /** The Circle the account owns whose members the own view lists. */
    val ownedCircleId: String? get() = ownedCircles.firstOrNull()?.id

    /**
     * "New circle" in the switcher: the account wears a band. Only a band's
     * owner can make a Circle (the rules check it), so a guardian with no band
     * is never offered one.
     */
    val canCreateCircle: Boolean get() = views.any { it is TrackView.Own }

    /**
     * The status card's "Create a circle": the own band is showing and the
     * account owns no Circle for it yet (after deleting its last one, say).
     * Not while the Circles read is failing, since that says nothing.
     */
    val showCreateCircle: Boolean
        get() = viewsResolved && selectedView is TrackView.Own && ownedCircles.isEmpty() && circlesError == null

    /**
     * Whose phones the own band's alerts reach (2026-12-07): the names of the
     * Circles the account owns, on the My band view, or empty when it owns
     * none ("No circle yet"). Null when the line is not shown: on a guarded
     * band, before the Circles are read, or while that read is failing.
     *
     * Only the Circles the account **owns** for its band: being a guardian
     * in someone else's Circle shares nothing of one's own, so two people
     * who look out for each other need a Circle each.
     */
    val alertAudience: List<String>?
        get() = if (viewsResolved && selectedView is TrackView.Own && circlesError == null) {
            ownedCircles.map { it.name }
        } else {
            null
        }

    /** Whether there is a position to put a marker on (D3, D4). */
    val hasFix: Boolean get() = location != null

    /**
     * **The map is always there (2026-12-07); what is on it is not.** The
     * band's position, its face and the alert pins show only while there is
     * something to follow, a panic or a tracking session under
     * [TrackViewModel.ACTIVE_WINDOW_MS] old. Otherwise the map is empty, on
     * the default Cebu view, labelled "No active alert": it never shows a
     * quiet wearer's last position, which is what the wearer agreed to. The
     * two exceptions show the face alone at one alert's place, never the
     * pins: a tapped signal ([focusedSignal]) and a check-in under 30
     * minutes old ([checkInOnMap]); that place is already on the alert's row.
     */
    val mapActive: Boolean get() = panicActive || trackingActive

    /**
     * The position the map may put the face on: [location] while
     * [mapActive]; otherwise the place of the signal the user tapped
     * ([focusedSignal]), or of a recent check-in ([checkInOnMap]); otherwise
     * null. [location] itself is kept (D3) for the moment the map is active
     * again; nothing draws it in between, so an untouched empty map never
     * shows a quiet wearer's last position.
     */
    val mapLocation: Alert.Location?
        get() = when {
            mapActive -> location ?: focusedSignal?.location ?: checkInOnMap?.location
            else -> focusedSignal?.location ?: checkInOnMap?.location
        }

    /** The band's face is on the map: a panic or tracking session, a tapped signal, or a recent check-in. */
    val bandOnMap: Boolean get() = mapActive || focusedSignal != null || checkInOnMap != null

    /** The pins the map may draw: [alertPins] while [mapActive], else none. */
    val mapPins: List<AlertPin> get() = if (mapActive) alertPins else emptyList()

    /** The open pin label, only while its pin can be on the map. */
    val mapPinLabel: AlertPinLabel? get() = pinLabel.takeIf { mapActive }

    /** The status card's headline. */
    val wearerStatus: WearerStatus
        get() = when {
            viewsResolved && selectedView == null -> WearerStatus.NO_BAND
            isLoading -> WearerStatus.LOADING
            panicActive -> WearerStatus.PANIC
            !hasReported -> WearerStatus.NO_REPORTS
            isOnline -> WearerStatus.REPORTING
            else -> WearerStatus.QUIET
        }

    /** The Circle whose members are listed and managed: the guarded one, or the one owned. */
    val membersCircleId: String?
        get() = when (val view = selectedView) {
            is TrackView.Guarding -> view.circle.id
            is TrackView.Own -> ownedCircleId
            null -> null
        }

    /** The wearer's name in a guarded Circle; null for the own band ("My band"). */
    val wearerName: String?
        get() = if (selectedView is TrackView.Guarding) {
            circleMembers.firstOrNull { it.role == CircleRole.WEARER }?.displayName?.ifBlank { null }
        } else {
            null
        }

    /**
     * The round re-centre button (D4) needs a position on the map to go back
     * to. Named for its view id, `track_navigate_button`.
     */
    val navigateEnabled: Boolean get() = mapLocation != null
}

/** The status card's headline, in the order [TrackUiState.wearerStatus] checks them. */
enum class WearerStatus {
    /** No own band and no Circle guarded: nothing to show. */
    NO_BAND,
    LOADING,
    /** A panic under [TrackViewModel.ACTIVE_WINDOW_MS] old. */
    PANIC,
    /** The band has never written `latest`. */
    NO_REPORTS,
    /** Reported within [BandStatus.ONLINE_THRESHOLD_MS]. */
    REPORTING,
    /** Quiet: an idle band legitimately sends nothing (FR-09). */
    QUIET
}

/** Live status options for the Life360-style wearer switcher. */
enum class WearerLiveStatus {
    SAFE,
    PANIC,
    OFFLINE
}

/**
 * The label over a tapped alert pin: its type and how long ago it was. The
 * Fragment words it ("Panic, 5 min ago") with the same strings and plurals as
 * the alert rows, because a ViewModel cannot reach a `plurals`.
 *
 * @param elapsed recomputed on [TrackViewModel]'s ticker, so the label ages
 *   while it is open; null when the timestamp could not be read.
 */
data class AlertPinLabel(
    val pin: AlertPin,
    val elapsed: Elapsed?
)
