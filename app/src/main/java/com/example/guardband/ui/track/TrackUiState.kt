package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.alert.AlertFormatting
import com.example.guardband.ui.alert.OnIt
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.device.BandPosition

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
     * The shown band's panic acknowledgements, uid to time (Batch C1), handed
     * over with the alerts: what "<name> is on it" on the stub reads.
     */
    val panicAcks: Map<Long, Map<String, Long>> = emptyMap(),

    /**
     * The shown band's panic statuses (Active, Acknowledged, Resolved),
     * handed over with the alerts. With [panicAcks], what decides whether
     * [bandPanic] is still unanswered ([PanicAcknowledgement]).
     */
    val panicStatuses: Map<Long, AlertStatus> = emptyMap(),

    /**
     * The newest check-in among the alerts, aged on the ticker, or null: the
     * stub's "Last check-in: 3 hr ago" line while its main line is another
     * type (2026-12-11), even when the check-in is long off the map.
     */
    val lastCheckIn: TrackSignal.Latest? = null,

    /**
     * The signal the stub's tap put on the map, or null. While set, the
     * band's face is drawn at its place instead of at [located], unless a
     * panic or tracking session is on ([mapLocation]): the user asked to see
     * where it was sent. It goes when a newer signal arrives, the band
     * changes, or Track is left.
     */
    val focusedSignal: Alert? = null,

    // ── The face pin (2026-12-11, feature/track-always-pin) ─────────────────

    /**
     * The band's newest message **with coordinates**, of any type, tracking
     * updates included ([com.example.guardband.data.repository.AlertRepository.observeLatestLocated]),
     * or null when it has never sent one. Where the face stands, however old
     * it is: the map is never empty for a band that has reported a position.
     */
    val located: Alert? = null,

    /** The located read has answered for the band on screen: null [located] then means "never". */
    val locatedLoaded: Boolean = false,

    /** How long ago [located] was sent, on the ticker; null when its time cannot be read. */
    val locatedElapsed: Elapsed? = null,

    /**
     * [located] is at least the stale threshold old
     * ([TrackViewModel.ACTIVE_WINDOW_MS]; shorter on a debug build for
     * testing), or its time cannot be read. Recomputed on the ticker.
     */
    val locatedStale: Boolean = false,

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
     * The signed-in account's own face (photo or initials), for the
     * switcher's "My band" row while another band is on screen. Set once,
     * from the session, like [markerFace]'s first value.
     */
    val ownFace: BandMarkerFace = BandMarkerFace(photoUrl = null, initials = ""),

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
     * the tracking updates that follow it, and goes when a check-in (or an
     * unknown type) arrives. A low-battery alert never ends it (2026-12-11):
     * it is skipped. The way to a panic whose pin the face hides.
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
     * [bandPanic] is under [TrackViewModel.ACKNOWLEDGED_CAP_MS] (24 h) old,
     * from its own timestamp: how long an acknowledged panic stays amber
     * ([PinStyle.ACKNOWLEDGED]). Recomputed on the ticker. An unanswered
     * panic ignores it: red has no limit.
     */
    val panicWithinCap: Boolean = false,

    /**
     * The account's emergency contacts have loaded, and there are none. A
     * failed read is not "none" ([TrackViewModel.onContactsChanged]).
     */
    val contactsMissing: Boolean = false,

    /** The contact prompt was dismissed for this account on this phone ([ContactPromptPrefs]). */
    val contactPromptDismissed: Boolean = false,

    // ── The sheet per view (2026-12-11, feature/track-sheet-views) ──────────

    /**
     * Place names the alert screens **already** found, by
     * [AlertPlaces.keyOf][com.example.guardband.ui.alert.AlertPlaces.keyOf]:
     * handed over with the alerts ([TrackViewModel.onAlertsChanged]). Track
     * never asks the geocoder for anything; [profilePlace] only reads these.
     */
    val placeNames: Map<String, String> = emptyMap(),

    /**
     * "See members" on the profile card revealed the Circle's member strip.
     * Cleared when the band changes, so another wearer's card opens without it.
     */
    val profileMembersShown: Boolean = false
) {
    /**
     * The view on screen is the account's own band (the band it wears,
     * `users/{uid}/band`; never the role hint): the sheet shows the Circle
     * and the recent alerts. False on a guarded band, which shows the
     * wearer's profile card ([showProfileSheet]), and with no view at all,
     * which keeps the Circle layout (with nothing in it) as before.
     */
    val isOwnBand: Boolean get() = selectedView is TrackView.Own

    /** The sheet shows a guarded wearer's profile card instead of the Circle and the alerts. */
    val showProfileSheet: Boolean get() = selectedView is TrackView.Guarding

    /**
     * Track's panic look (Stitch home_track_watcher_alert, 2026-12-12): the
     * red top fade, the red-ringed pill, bell and round controls, the solid
     * red signal stub and the red edge on the sheet. Exactly while the face
     * is red ([PinStyle.PANIC]: a panic nobody has answered), on any view.
     */
    val panicChrome: Boolean get() = pinStyle == PinStyle.PANIC

    /**
     * The profile card's panic form: a guarded wearer's band with a panic
     * nobody has answered. The chips give way to "Panic triggered" and the
     * buttons to Track incident, which opens [bandPanic]'s Incident view.
     */
    val showProfilePanic: Boolean get() = showProfileSheet && panicChrome && bandPanic != null

    /**
     * The green plus over the map, which opens the invite (Safety → Circles):
     * only on the own band, once the views are read and the account's
     * Circle exists. Hidden on a guarded band, for a guardian with no band,
     * and while the Circle is not there yet (the Home gate makes a missing
     * one in the background), since there is nothing to invite to.
     */
    val showInviteButton: Boolean
        get() = isOwnBand && !isViewsLoading && ownedCircleId != null

    /**
     * The profile card's status chip, in the Device tab's words and from the
     * same helper ([BandReport.isReporting], [BandReport.elapsed], through
     * [isOnline] and [elapsed]): "Reporting", else "Last seen 5 min ago".
     * **Never "Online"**: the band sends only on events, so nothing can know
     * that. Hidden while loading and for a band that has never reported.
     */
    val profileStatus: ProfileStatus
        get() = when {
            isLoading || !hasReported -> ProfileStatus.Hidden
            isOnline -> ProfileStatus.Reporting
            else -> elapsed?.let { ProfileStatus.LastSeen(it) } ?: ProfileStatus.LastSeenUnknown
        }

    /**
     * The battery chip's low colour: the last known [battery] at or below
     * [AlertFormatting.LOW_BATTERY_PERCENT], by [BandReport]'s rule. The chip
     * is hidden with no reading.
     */
    val profileBatteryLow: Boolean
        get() = BandReport(battery = battery).isBatteryLow

    /** The "Check-in · 4:12 PM" chip's check-in; null (no chip) when the band has never checked in. */
    val profileCheckIn: Alert?
        get() = lastCheckIn?.alert

    /**
     * The profile card's address: the band's last known position
     * ([located]), named by the Device tab's rule
     * ([BandPosition.of]):
     * an alert's position by a name already found, a tracking update's as
     * "On the move", never looked up here.
     */
    val profilePlace: BandPosition
        get() = BandPosition.of(
            location = located?.location,
            fromTracking = located?.alertType() == AlertType.TRACKING_UPDATE,
            placeNames = placeNames
        )

    /**
     * The guarded Circle's member strip shows on the profile card: after
     * "See members", and only while there is a Circle to list.
     */
    val showProfileMembers: Boolean
        get() = showProfileSheet && profileMembersShown && membersCircleId != null

    /**
     * "<name> is on it" for the stub, when its signal is a panic someone
     * acknowledged (Batch C1); the names are the shown Circle's members.
     */
    val signalOnIt: OnIt?
        get() {
            val latest = signal as? TrackSignal.Latest ?: return null
            if (latest.type != AlertType.PANIC) return null
            return OnIt.of(panicAcks[latest.alert.sequenceId].orEmpty(), circleMembers)
        }

    /**
     * "Add an emergency contact" (2026-12-06): on the account's own band
     * only, since only a wearer's band texts anyone, while it has no
     * contacts, until dismissed (a dismissal lasts until the account has a
     * contact again). A nudge, never a gate.
     */
    val showContactPrompt: Boolean
        get() = selectedView is TrackView.Own && contactsMissing && !contactPromptDismissed

    /** Each guarded band's switcher label, by view key ([TrackViews.labelsOf]). */
    val wearerLabels: Map<String, String> get() = TrackViews.labelsOf(views)

    /** The Circle the account owns whose members the own view lists. */
    val ownedCircleId: String? get() = ownedCircles.firstOrNull()?.id

    /** Whether there is a position to put a marker on (D3, D4). */
    val hasFix: Boolean get() = location != null

    /**
     * A panic or a tracking session under [TrackViewModel.ACTIVE_WINDOW_MS]
     * old: the small alert pins show only then ([mapPins]), and a tap on
     * the stub follows the band rather than moving the face. **The face
     * itself no longer waits for it** (2026-12-11, notice 1.7): it stands at
     * the band's last known position ([located]) however long the band has
     * been quiet, grey when stale ([pinStyle]).
     */
    val mapActive: Boolean get() = panicActive || trackingActive

    /**
     * Where the face stands: [located] during a panic or tracking session
     * (the tapped signal's place only if there is none yet); otherwise the
     * place of the signal the user tapped ([focusedSignal]), else [located].
     * Null only when the band has never sent coordinates (and nothing with
     * a place was tapped).
     */
    val mapLocation: Alert.Location?
        get() = when {
            mapActive -> located?.location ?: focusedSignal?.location
            else -> focusedSignal?.location ?: located?.location
        }

    /** The band's face is on the map: it has a place to stand. */
    val bandOnMap: Boolean get() = mapLocation != null

    /** [bandPanic] has been answered, acknowledged or resolved ([PanicAcknowledgement]). */
    val bandPanicAcknowledged: Boolean
        get() = bandPanic?.let { PanicAcknowledgement.isAcknowledged(it.sequenceId, panicAcks, panicStatuses) } ?: false

    /** Where [bandPanic] stands; null with no current panic. */
    val bandPanicAnswer: PanicAnswer?
        get() = bandPanic?.let { PanicAcknowledgement.answerOf(it.sequenceId, panicAcks, panicStatuses) }

    /**
     * How the face is drawn: red while a panic is unanswered, however old;
     * amber while it is acknowledged, not resolved and within
     * [panicWithinCap] (2026-12-11); otherwise faded once [located] is stale;
     * otherwise in full colour. A resolved panic, or one past the cap,
     * follows the normal rules.
     */
    val pinStyle: PinStyle
        get() = when {
            bandPanic != null && !bandPanicAcknowledged -> PinStyle.PANIC
            bandPanicAnswer == PanicAnswer.ACKNOWLEDGED && panicWithinCap -> PinStyle.ACKNOWLEDGED
            locatedStale -> PinStyle.STALE
            else -> PinStyle.LIVE
        }

    /**
     * "Last seen 2 hr ago" ([locatedElapsed]) under a faded face: shown with
     * [PinStyle.STALE] while the face stands at [located], not at a tapped
     * signal's place. Shown even when the time cannot be read.
     */
    val showStaleLabel: Boolean
        get() = pinStyle == PinStyle.STALE && bandOnMap && mapLocation == located?.location

    /**
     * "Acknowledged · Last seen 2 hr ago" ([locatedElapsed]) under an amber
     * face (2026-12-11): always shown with [PinStyle.ACKNOWLEDGED], however
     * recent, so an amber pin never looks live; not while a tapped signal
     * moves the face elsewhere.
     */
    val showAcknowledgedLabel: Boolean
        get() = pinStyle == PinStyle.ACKNOWLEDGED && bandOnMap && mapLocation == located?.location

    /**
     * The band has been read and has never sent coordinates: no face can be
     * drawn, so the stub explains the empty map ("No location yet").
     */
    val noLocationYet: Boolean
        get() = !(viewsResolved && selectedView == null) && locatedLoaded && located == null

    /**
     * Where the stub's panic stands (2026-12-11): "Panic alert" in red,
     * "Panic acknowledged" in amber, "Panic resolved" in green. Null when the
     * signal is not a panic.
     */
    val signalPanicAnswer: PanicAnswer?
        get() {
            val latest = signal as? TrackSignal.Latest ?: return null
            if (latest.type != AlertType.PANIC) return null
            return PanicAcknowledgement.answerOf(latest.alert.sequenceId, panicAcks, panicStatuses)
        }

    /** The stub's signal is a panic acknowledged and not resolved: "Panic acknowledged", amber. */
    val signalAcknowledged: Boolean
        get() = signalPanicAnswer == PanicAnswer.ACKNOWLEDGED

    /**
     * The stub's "Last check-in" line: when its main line is not a check-in
     * itself, and [signalBatteryLow] does not take the line.
     */
    val lastCheckInLine: TrackSignal.Latest?
        get() {
            val latest = signal as? TrackSignal.Latest ?: return null
            if (signalBatteryLow != null) return null
            return lastCheckIn.takeIf { latest.type != AlertType.CHECKIN }
        }

    /**
     * The level for a low-battery signal's header, "Low battery · 15%"
     * (2026-12-11); null under any other signal, and for a low-battery alert
     * that carries no reading (plain "Low battery").
     */
    val signalBatteryPercent: Int?
        get() {
            val latest = signal as? TrackSignal.Latest ?: return null
            if (latest.type != AlertType.LOW_BATTERY) return null
            return latest.alert.battery?.percent
        }

    /**
     * The stub's "Battery low: 15%" line (2026-12-11): the band's last known
     * [battery] at or below [AlertFormatting.LOW_BATTERY_PERCENT], under a
     * check-in, an unanswered panic, or an acknowledged one within
     * [panicWithinCap] (the panics the stub stays on through a low-battery
     * alert). Null under any other signal (a low-battery signal says its
     * level in the header; a resolved panic, or one past the cap, keeps its
     * usual line), and once a report comes in above the level.
     */
    val signalBatteryLow: Alert.Battery?
        get() {
            val latest = signal as? TrackSignal.Latest ?: return null
            val low = battery?.takeIf { it.percent <= AlertFormatting.LOW_BATTERY_PERCENT } ?: return null
            return when (latest.type) {
                AlertType.CHECKIN -> low
                AlertType.PANIC -> when (signalPanicAnswer) {
                    PanicAnswer.UNANSWERED -> low
                    PanicAnswer.ACKNOWLEDGED -> low.takeIf { panicWithinCap }
                    else -> null
                }
                else -> null
            }
        }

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

    /**
     * The wearer's name in a guarded Circle, as others see it (their display
     * name, else their first name); null for the own band ("My band").
     */
    val wearerName: String?
        get() = if (selectedView is TrackView.Guarding) {
            circleMembers.firstOrNull { it.role == CircleRole.WEARER }?.shownName?.ifBlank { null }
        } else {
            null
        }

    /**
     * The round re-centre button (D4) needs a position on the map to go back
     * to. Named for its view id, `track_navigate_button`.
     */
    val navigateEnabled: Boolean get() = mapLocation != null
}

/**
 * The profile card's status chip ([TrackUiState.profileStatus]): the Device
 * tab's wording, never "Online".
 */
sealed interface ProfileStatus {
    /** No chip: still loading, or the band has never reported. */
    object Hidden : ProfileStatus

    /** Reported within [BandStatus.ONLINE_THRESHOLD_MS]: "Reporting". */
    object Reporting : ProfileStatus

    /** "Last seen 5 min ago". */
    data class LastSeen(val elapsed: Elapsed) : ProfileStatus

    /** Reported, but its time cannot be read: "Last seen: time unknown". */
    object LastSeenUnknown : ProfileStatus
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
