package com.example.guardband.ui.track

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.BandRepository
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.data.repository.BandSelectionStore
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.CircleSelectionStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Track tab: the band's last known position and how it is doing right now.
 *
 * **It reads `devices/{id}/latest`,** which is the one screen that should.
 * `latest` is overwritten by every payload including a TRACKING_UPDATE, which
 * is exactly what this tab wants - the newest ping, whatever kind it was - and
 * exactly why the Alert history screen derives its card from history
 * instead (D2).
 *
 * Two things here are less obvious than they look:
 *
 *  - **The last known position is retained** across reports that carry none
 *    (D3). A tracking ping with no GPS fix means "the band is talking but
 *    cannot see the sky", and blanking the map in that moment would throw away
 *    the most useful thing on screen.
 *  - **Staleness is recomputed on a timer,** not only when data arrives. A band
 *    that goes quiet produces no emission to react to, so without
 *    [staleTicks] the badge could never flip from online to offline - it would
 *    sit on whatever it said when the last report landed.
 *
 * The Check-in pill reads the wearer's latest check-in (FR-10) through its own
 * subscription, and its "X ago" is recomputed on the same ticker. It is a
 * status, not an action: nothing here can send a check-in, because only the
 * band does.
 *
 * The marker's face, [TrackUiState.markerFace], is worked out once, from the
 * session, in [markerFace]: the one place that decides whose picture marks
 * the band.
 *
 * **Recent alerts are pins** ([TrackUiState.alertPins], 2026-10-27), chosen by
 * [AlertPinSelector] from the list the Fragment hands over in
 * [onAlertsChanged]: the recent-alerts sheet's own, so no listener is added
 * here. A tapped pin opens a label ([TrackUiState.pinLabel]) that ages on the
 * staleness ticker, or, for a panic, its Incident view. The band's bubble
 * offers "View incident" while [TrackUiState.bandPanic] is set
 * ([onViewIncidentClicked]). Both send [TrackEvent.OpenIncident], which the
 * Fragment hands to the host's one incident opener.
 *
 * **One band at a time, status first (2026-12-06, docs/circles.md).** Track
 * shows the account's own band or one Circle it guards ([TrackViews]); picking
 * one points [BandSelectionStore] at that band, so this screen, the sheet and
 * Alert history all follow it. The members listed are that Circle's (the own
 * band's: the Circle the account owns). The screen leads with the wearer's
 * status ([TrackUiState.wearerStatus]). The map is always shown, and since
 * 2026-12-11 (notice 1.7) so is the band's face, at its newest message with
 * coordinates ([TrackUiState.located], [observeLocated]): red while a panic is
 * unanswered, faded with "Last seen" once stale ([TrackUiState.pinStyle]).
 * The small alert pins still show only during a panic or a tracking session
 * ([TrackUiState.mapActive], 2026-12-07).
 *
 * Nothing here logs. The state holds the wearer's coordinates, and the face a
 * photo link.
 *
 * @param layerPrefs where the picked base map is kept, so the map reopens on
 *   it. Read once, for the first state.
 * @param staleTicks fires the staleness recompute. Injected so a test can
 *   drive it by hand, or pass an empty flow and be sure nothing is ticking in
 *   the background.
 */
class TrackViewModel(
    private val alertRepository: AlertRepository,
    private val authRepository: AuthRepository,
    private val layerPrefs: MapLayerPrefs,
    private val clock: Clock = Clock.SYSTEM,
    private val staleTicks: Flow<Unit> = defaultStaleTicks(),
    private val bandSelectionStore: BandSelectionStore? = null,
    private val circleRepository: CircleRepository? = null,
    private val circleSelectionStore: CircleSelectionStore? = null,
    private val bandRepository: BandRepository? = null,
    private val contactPromptPrefs: ContactPromptPrefs? = null,
    /** When the face pin turns stale ([TrackUiState.locatedStale]): [ACTIVE_WINDOW_MS]; a test may pass another. */
    private val staleAfterMs: Long = ACTIVE_WINDOW_MS,
    /**
     * How long after its timestamp an acknowledged panic stays amber
     * ([TrackUiState.panicWithinCap]): [ACKNOWLEDGED_CAP_MS]; a test may pass
     * another.
     */
    private val acknowledgedCapMs: Long = ACKNOWLEDGED_CAP_MS
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        TrackUiState(
            markerFace = markerFace(),
            ownFace = markerFace(),
            selectedLayer = layerPrefs.layer,
            contactPromptDismissed = authRepository.currentUser()?.id
                ?.let { contactPromptPrefs?.isDismissed(it) } ?: false
        )
    )
    val uiState: StateFlow<TrackUiState> = _uiState.asStateFlow()

    private val _events = Channel<TrackEvent>(Channel.BUFFERED)
    val events: Flow<TrackEvent> = _events.receiveAsFlow()

    /**
     * What the band's reports add up to: retained position and battery, and
     * when it last reported. [BandReport] holds the rules, shared with the
     * Device tab. Kept outside [uiState] because it is an input to what the
     * state shows, not something the screen renders.
     */
    private var band: BandReport = BandReport.NONE

    /** The newest report from `latest`, for [TrackUiState.trackingActive]. */
    private var latestAlert: Alert? = null

    /** The live subscription, cancelled and replaced on retry. */
    private var observeJob: Job? = null

    /** The located read behind the face pin ([TrackUiState.located]), replaced with [observeJob]. */
    private var locatedJob: Job? = null

    /** Whether the alert list behind [pinSource] has loaded, and whether it failed. Inputs to [TrackUiState.signal]. */
    private var alertsLoaded = false
    private var alertsFailed = false

    /**
     * The alerts the pins are chosen from, as last handed over by
     * [onAlertsChanged]. Kept so a new band position can re-choose them: a
     * pin under the face is dropped.
     */
    private var pinSource: List<Alert> = emptyList()

    // ── Inputs to TrackViews ─────────────────────────────────────────────────
    private var ownBand: String? = null
    private var circles: List<Circle> = emptyList()
    private var bandsRead = bandRepository == null
    private var circlesRead = circleRepository == null

    /** The last Circles read succeeded, so a stored view it lacks is really gone. */
    private var circlesReadOk = false

    /**
     * Circles whose members read said "not a member" (removed, or the Circle
     * deleted) before the Circle list caught up. Left out of the views at
     * once; an id leaves this set when the list stops carrying it, so a later
     * rejoin shows again.
     */
    private val lostCircleIds = mutableSetOf<String>()

    /** Whether Track picks its band from views (false only in older tests built without repositories). */
    private val usesViews = bandRepository != null || circleRepository != null

    /** The members subscription and the Circle it is for. */
    private var membersJob: Job? = null
    private var membersCircleId: String? = null

    init {
        observeLatest()
        observeLocated()
        viewModelScope.launch {
            staleTicks.collect { recomputeStaleness() }
        }
        observeViews()
    }

    /**
     * The account's own band and its Circles, both live: a band paired, a
     * Circle joined or a removal on another phone changes what Track offers
     * straight away. Without either repository (older tests) there is no view
     * at all and the band shown is whatever [alertRepository] follows.
     */
    private fun observeViews() {
        if (bandRepository == null && circleRepository == null) return
        _uiState.update { it.copy(isViewsLoading = true) }
        bandRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeBands().collect { bands ->
                    ownBand = BandSelection.ownBandOf(bands)
                    bandsRead = true
                    refreshViews()
                }
            }
        }
        circleRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeMyCircles().collect { result ->
                    result
                        .onSuccess { list ->
                            circles = list
                            circlesReadOk = true
                            lostCircleIds.retainAll(list.map { it.id }.toSet())
                            _uiState.update { it.copy(circlesError = null) }
                        }
                        .onFailure { err ->
                            circlesReadOk = false
                            _uiState.update { it.copy(circlesError = circleMessageFor(err)) }
                        }
                    circlesRead = true
                    refreshViews()
                }
            }
        }
        bandSelectionStore?.let { store ->
            viewModelScope.launch { store.selected.collect(::onBandRequested) }
        }
    }

    /**
     * Something other than Track chose the band: a tapped alert notification
     * (2026-12-06, [com.example.guardband.ui.home.HomeViewModel.onLaunchTargetRequested]).
     * Track shows the view that has [bandId] and remembers it. A band no view
     * has (a Circle since left) is refused: Track writes its own band back, so
     * the alert screens never show a band Track does not.
     */
    private fun onBandRequested(bandId: String?) {
        val state = _uiState.value
        if (!state.viewsResolved) return
        val current = state.selectedView
        if (bandId == current?.bandId) return
        // The stored view first, when it shows that band: a `/join` link for
        // one of two Circles on the same band names which (HomeViewModel).
        val storedKey = circleSelectionStore?.selected?.value
        val match = state.views.firstOrNull { it.bandId == bandId && it.key == storedKey }
            ?: state.views.firstOrNull { it.bandId == bandId }
        if (match != null) {
            circleSelectionStore?.select(match.key)
            select(match)
        } else {
            bandSelectionStore?.select(current?.bandId)
        }
    }

    /** Works out [TrackUiState.views] again and keeps the selection on a view still offered. */
    private fun refreshViews() {
        if (!bandsRead || !circlesRead) return
        val myUid = authRepository.currentUser()?.id
        val live = circles.filterNot { it.id in lostCircleIds }
        val views = TrackViews.of(ownBand, live, myUid)
        val current = _uiState.value.selectedView
        val storedKey = circleSelectionStore?.selected?.value
        val stored = TrackViews.choose(views, storedKey ?: current?.key)
        // A band chosen while Track was not looking (a tapped notification
        // before this ViewModel existed) wins over the stored view, if a view has it.
        val requested = bandSelectionStore?.selected?.value
        val target = views.firstOrNull { requested != null && stored?.bandId != requested && it.bandId == requested }
            ?.also { circleSelectionStore?.select(it.key) }
            ?: stored
        // A remembered Circle the account is no longer in is forgotten, so a
        // later launch (or a rejoin) does not reopen on it. Only after a good
        // read: a failed one says nothing about membership.
        if (circlesReadOk && storedKey != null && views.none { it.key == storedKey }) {
            circleSelectionStore?.select(target?.key)
        }
        _uiState.update {
            it.copy(
                views = views,
                isViewsLoading = false,
                viewsResolved = true,
                ownedCircles = TrackViews.ownedCirclesOf(live, myUid)
            )
        }
        select(target)
    }

    /**
     * The members read of [circleId] said the account is no longer in it
     * (removed by the owner, or the Circle deleted): its view goes now, before
     * the Circle list catches up, and Track falls back to the own band or the
     * empty state. Its band's listeners end with the band change in [select].
     */
    private fun onMembershipLost(circleId: String) {
        if (!lostCircleIds.add(circleId)) return
        refreshViews()
    }

    /**
     * The switcher: show [key]'s view ([TrackView.key]). Remembered per phone,
     * so Track reopens on it.
     */
    fun onViewSelected(key: String) {
        val view = _uiState.value.views.firstOrNull { it.key == key } ?: return
        circleSelectionStore?.select(view.key)
        select(view)
    }

    private fun select(view: TrackView?) {
        val previous = _uiState.value.selectedView
        val bandChanged = view?.bandId != previous?.bandId || (view == null) != (previous == null)
        if (view != previous) _uiState.update { it.copy(selectedView = view) }
        if (bandChanged) {
            resetSingleBandTracking(faceFor(view, emptyList()))
            bandSelectionStore?.select(view?.bandId)
            // The alert repository follows the store; re-subscribing as well
            // covers two views on one band, where it would not re-emit.
            observeLatest()
            observeLocated()
        }
        syncMembers()
        recomputeSignal()
    }

    /** Follows the members of [TrackUiState.membersCircleId], and only that Circle. */
    private fun syncMembers() {
        val circleId = _uiState.value.membersCircleId
        if (circleId == membersCircleId) return
        membersJob?.cancel()
        membersJob = null
        membersCircleId = circleId
        _uiState.update { it.copy(circleMembers = emptyList(), circleMembersError = null) }
        val repo = circleRepository ?: return
        if (circleId == null) return
        membersJob = viewModelScope.launch {
            repo.observeCircleMembers(circleId).collect { result ->
                result
                    .onSuccess { members ->
                        _uiState.update {
                            it.copy(
                                circleMembers = members,
                                circleMembersError = null,
                                markerFace = faceFor(it.selectedView, members)
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(circleMembers = emptyList(), circleMembersError = circleMessageFor(err))
                        }
                        if (err == CircleError.NotMember) onMembershipLost(circleId)
                    }
            }
        }
    }

    /**
     * Re-subscribes after a failure.
     *
     * Cancelling [observeJob] cancels the repository's `callbackFlow`, whose
     * `awaitClose` removes the database listener, so a retry replaces the
     * listener rather than stacking a second one on top of it.
     */
    fun onRetryClicked() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        observeLatest()
        observeLocated()
    }

    /** Manage Circle (on the Safety tab): the guarded Circle, or the one the account owns. */
    fun onManageCircleClicked() {
        val circleId = _uiState.value.membersCircleId ?: return
        _events.trySend(TrackEvent.OpenCircleOnSafety(circleId))
    }

    /**
     * The green plus on the own band (2026-12-11): the existing invite, on
     * the Safety tab's Circles section, where Create invite is the one tap
     * that makes a code. Nothing is created here. Ignored when the plus is
     * not offered ([TrackUiState.showInviteButton]): a tap racing a switch.
     */
    fun onInviteGuardianClicked() {
        if (!_uiState.value.showInviteButton) return
        _events.trySend(TrackEvent.OpenInvite)
    }

    /**
     * "See members" on a guarded wearer's profile card: shows (or hides
     * again) the Circle's member strip in the sheet, from the members
     * listener Track already has. Only on the profile card.
     */
    fun onSeeMembersClicked() {
        if (!_uiState.value.showProfileSheet) return
        _uiState.update { it.copy(profileMembersShown = !it.profileMembersShown) }
    }

    /** Manage one of the Circles the account owns, from the switcher on its own band. */
    fun onManageOwnedCircleClicked(circleId: String) {
        if (_uiState.value.ownedCircles.none { it.id == circleId }) return
        _events.trySend(TrackEvent.OpenCircleOnSafety(circleId))
    }

    /**
     * The host-scoped contacts list, handed over by the Fragment (no listener
     * of its own). Only a list that loaded counts: a failed read says nothing
     * about whether there are contacts. A loaded list with a contact in it
     * clears a dismissal, so the prompt returns if the list goes back to none.
     */
    fun onContactsChanged(loaded: Boolean, count: Int) {
        val missing = loaded && count == 0
        if (_uiState.value.contactsMissing != missing) _uiState.update { it.copy(contactsMissing = missing) }
        if (loaded && count > 0 && _uiState.value.contactPromptDismissed) {
            authRepository.currentUser()?.id?.let { contactPromptPrefs?.clear(it) }
            _uiState.update { it.copy(contactPromptDismissed = false) }
        }
    }

    /** The prompt's close button: gone for this account on this phone while it has no contacts. */
    fun onContactPromptDismissed() {
        authRepository.currentUser()?.id?.let { contactPromptPrefs?.dismiss(it) }
        _uiState.update { it.copy(contactPromptDismissed = true) }
    }

    /** Join a Circle, from the switcher or the "nothing to show" card. */
    fun onJoinCircleClicked() {
        _events.trySend(TrackEvent.OpenJoinCircle)
    }

    /**
     * D7: the user picked a base map in the layer picker. View-only state goes
     * through the Fragment (the picker is a dialog, like recentering is a
     * camera move), so this only records the choice; the Fragment re-applies the
     * tile source when [TrackUiState.selectedLayer] changes. The choice is
     * also saved, so the map reopens on it after the app is closed.
     */
    fun onLayerSelected(layer: MapLayer) {
        if (_uiState.value.selectedLayer == layer) return
        layerPrefs.layer = layer
        _uiState.update { it.copy(selectedLayer = layer) }
    }

    /**
     * The alerts behind the recent-alerts sheet, handed over by the Fragment
     * from the host-scoped
     * [AlertViewModel][com.example.guardband.ui.alert.AlertViewModel], which
     * already reads the history window for the sheet and Alert history. Taking
     * them from there rather than from the repository means the pins add no
     * second history listener, and can never disagree with the sheet.
     *
     * The pins are re-chosen ([AlertPinSelector]); an open label whose pin is
     * no longer among them closes.
     */
    fun onAlertsChanged(
        alerts: List<Alert>,
        loaded: Boolean = true,
        failed: Boolean = false,
        panicAcks: Map<Long, Map<String, Long>> = emptyMap(),
        panicStatuses: Map<Long, AlertStatus> = emptyMap(),
        placeNames: Map<String, String> = emptyMap()
    ) {
        if (panicAcks != _uiState.value.panicAcks) _uiState.update { it.copy(panicAcks = panicAcks) }
        // Names the alert screens already found: the profile card reads them, and asks for none.
        if (placeNames != _uiState.value.placeNames) _uiState.update { it.copy(placeNames = placeNames) }
        if (panicStatuses != _uiState.value.panicStatuses) _uiState.update { it.copy(panicStatuses = panicStatuses) }
        pinSource = forShownBand(alerts)
        alertsLoaded = loaded
        alertsFailed = failed
        recomputePins()
    }

    /**
     * The signal stub was tapped (2026-12-07). With no band, it opens the
     * join step. With a signal, it puts the band's face on the map at that
     * signal's place, or where the band is during a panic or tracking
     * session ([TrackUiState.mapLocation]), and asks the Fragment to centre
     * on it and open its bubble ([TrackEvent.ShowBandOnMap]); a panic's
     * bubble offers "View incident". A signal with no place of its own says
     * so, outside a panic or tracking session, and the face stays where it
     * is.
     */
    fun onSignalClicked() {
        val state = _uiState.value
        when (val signal = state.signal) {
            TrackSignal.NoBand -> _events.trySend(TrackEvent.OpenJoinCircle)
            is TrackSignal.Latest -> {
                val focused = state.copy(focusedSignal = signal.alert)
                if (focused.mapLocation == null || (!state.mapActive && signal.alert.location == null)) {
                    _events.trySend(TrackEvent.ShowMessage(MSG_SIGNAL_NO_LOCATION))
                    return
                }
                _uiState.update { it.copy(focusedSignal = signal.alert, pinLabel = null) }
                _events.trySend(TrackEvent.ShowBandOnMap)
            }
            else -> Unit
        }
    }

    /**
     * Track was left (a tab switch, a pushed screen): a tapped signal comes
     * off the map, so the face is back at the band's last known position on
     * return.
     */
    fun onTrackHidden() {
        if (_uiState.value.focusedSignal != null) _uiState.update { it.copy(focusedSignal = null) }
    }

    /**
     * Only the shown band's alerts, and none with no band shown (2026-12-07).
     * The list comes from a host-scoped ViewModel that may still hold another
     * band's alerts for a moment after a switch, and is handed over again on
     * every one of its emissions (its 30 s tick among them): taken unfiltered,
     * that brought a removed Circle's panic, pins and map back.
     */
    private fun forShownBand(alerts: List<Alert>): List<Alert> {
        if (!usesViews) return alerts
        val bandId = _uiState.value.selectedView?.bandId ?: return emptyList()
        return alerts.filter { it.deviceId == bandId }
    }

    /**
     * A pin was tapped. A panic's opens its Incident view
     * ([TrackEvent.OpenIncident]); any other type's opens its label. A pin no
     * longer on the map (a tap racing an update) is ignored.
     */
    fun onAlertPinTapped(alert: Alert) {
        val pin = _uiState.value.alertPins.firstOrNull { it.alert.sequenceId == alert.sequenceId }
            ?: return
        if (pin.type == AlertType.PANIC) {
            _events.trySend(TrackEvent.OpenIncident(pin.alert))
            return
        }
        _uiState.update { it.copy(pinLabel = AlertPinLabel(pin, elapsedOf(pin.alert))) }
    }

    /**
     * "View incident" on the band's bubble: opens [TrackUiState.bandPanic]'s
     * Incident view. Does nothing when the bubble offers none (the action is
     * hidden then; this guards a tap racing a check-in).
     */
    fun onViewIncidentClicked() {
        val panic = _uiState.value.bandPanic ?: return
        _events.trySend(TrackEvent.OpenIncident(panic))
    }

    /**
     * The map was tapped anywhere that is not a pin - the map itself, the
     * band's marker, or the open label - so the label closes. A pin's tap
     * arrives here first and then reopens its own label.
     */
    fun onMapTapped() {
        if (_uiState.value.pinLabel == null) return
        _uiState.update { it.copy(pinLabel = null) }
    }

    /**
     * **Whose face marks the band. The one place that decides it.**
     *
     * Today it is the signed-in user's own, because there is no wearer or
     * guardian yet: whoever is looking is the only person the app knows. Once
     * roles or pairing exist, the wearer's photo and name belong here instead,
     * and nothing else has to change. The session is read synchronously, so
     * the first state already carries it.
     */
    private fun markerFace(): BandMarkerFace = BandMarkerFace.of(
        person = authRepository.currentUser(),
        providers = authRepository.currentUserProviders()
    )

    /**
     * Whose face marks the band: the session's for the own band, the wearer's
     * (from their member record) in a guarded Circle, and initials-free blank
     * until the members arrive.
     */
    private fun faceFor(view: TrackView?, members: List<CircleMember>): BandMarkerFace = when (view) {
        is TrackView.Guarding -> members.firstOrNull { it.role == CircleRole.WEARER }
            ?.let { BandMarkerFace.ofMember(name = it.displayName, photoUrl = it.photoUrl) }
            ?: BandMarkerFace(photoUrl = null, initials = "")
        else -> markerFace()
    }

    private fun resetSingleBandTracking(nextFace: BandMarkerFace) {
        band = BandReport.NONE
        latestAlert = null
        pinSource = emptyList()
        alertsLoaded = false
        alertsFailed = false
        _uiState.update {
            it.copy(
                isLoading = true,
                hasReported = false,
                location = null,
                battery = null,
                isOnline = false,
                elapsed = null,
                errorMessage = null,
                signal = TrackSignal.Loading,
                lastCheckIn = null,
                focusedSignal = null,
                located = null,
                locatedLoaded = false,
                locatedElapsed = null,
                locatedStale = false,
                markerFace = nextFace,
                alertPins = emptyList(),
                pinLabel = null,
                bandPanic = null,
                trackingActive = false,
                panicActive = false,
                panicWithinCap = false,
                profileMembersShown = false
            )
        }
    }

    private fun observeLatest() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            alertRepository.observeLatestAlert().collect { result ->
                result
                    .onSuccess { alert -> render(alert) }
                    .onFailure { error -> reportFailure(error) }
            }
        }
    }

    /**
     * The band's newest message with coordinates, for the face pin
     * ([TrackUiState.located]). A lost read clears the band like `latest`'s
     * does; any other failure keeps the face where it is, and `latest`'s
     * read is the one that reports it.
     */
    private fun observeLocated() {
        locatedJob?.cancel()
        locatedJob = viewModelScope.launch {
            alertRepository.observeLatestLocated().collect { result ->
                result
                    .onSuccess { alert -> renderLocated(alert) }
                    .onFailure { error -> if (AlertError.endsAccess(error)) reportFailure(error) }
            }
        }
    }

    private fun renderLocated(alert: Alert?) {
        val now = clock.nowMillis()
        _uiState.update {
            it.copy(
                located = alert,
                locatedLoaded = true,
                locatedElapsed = alert?.let(::elapsedOf),
                locatedStale = alert != null && !isWithin(alert, now, staleAfterMs)
            )
        }
    }

    /**
     * A null alert is the repository's explicit "the band has never reported",
     * not a failure. That clears everything rather than retaining a position:
     * the record is gone, so there is nothing to be the last known anything.
     */
    private fun render(alert: Alert?) {
        band = band.after(alert)
        latestAlert = alert
        if (alert == null) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    hasReported = false,
                    location = null,
                    battery = null,
                    isOnline = false,
                    elapsed = null,
                    errorMessage = null
                )
            }
            recomputePins()
            return
        }

        _uiState.update {
            it.copy(
                isLoading = false,
                hasReported = true,
                // D3, and the same rule for battery: a report that omits one of
                // these is a report, not an erasure. BandReport applies it.
                location = band.location,
                battery = band.battery,
                errorMessage = null
            )
        }
        // The face may have moved onto, or off, a pin.
        recomputePins()
        recomputeStaleness()
    }

    /**
     * Re-chooses the pins from [pinSource] around the band's current marker.
     * An open label stays open, aged afresh, while its pin is still chosen,
     * and closes when it is not. An unchanged choice copies an equal state,
     * which the StateFlow drops, so a walking band moving the face costs the
     * screen nothing.
     */
    private fun recomputePins() {
        _uiState.update { state ->
            val pins = AlertPinSelector.select(pinSource, state.location)
            val label = state.pinLabel?.let { open ->
                pins.firstOrNull { it.alert.sequenceId == open.pin.alert.sequenceId }
                    ?.let { pin -> AlertPinLabel(pin, elapsedOf(pin.alert)) }
            }
            val panic = latestPanic()
            state.copy(
                alertPins = pins,
                pinLabel = label,
                bandPanic = panic,
                panicActive = isRecent(panic, clock.nowMillis()),
                panicWithinCap = isWithin(panic, clock.nowMillis(), acknowledgedCapMs)
            )
        }
        recomputeSignal()
    }

    /**
     * [TrackUiState.signal] from [pinSource]'s newest non-tracking alert,
     * aged by the clock, and [TrackUiState.lastCheckIn] from its newest
     * check-in. A tapped signal stays on the map only while it is still the
     * newest: a newer one takes it off.
     *
     * An unanswered panic, and an acknowledged one within
     * [acknowledgedCapMs], stays the signal through the low-battery alerts
     * after it (2026-12-11, [latestPanic]): the battery goes on the stub's
     * second line ([TrackUiState.signalBatteryLow]) instead of hiding the
     * panic, so the stub and the face agree. A resolved panic, or one past
     * the cap, gives way to the newest alert.
     */
    private fun recomputeSignal() {
        val newest = pinSource
            .filter { it.alertType() != AlertType.TRACKING_UPDATE }
            .maxByOrNull { it.sequenceId }
        val panic = latestPanic()
        val panicWithinCap = isWithin(panic, clock.nowMillis(), acknowledgedCapMs)
        val lastCheckIn = pinSource
            .filter { it.alertType() == AlertType.CHECKIN }
            .maxByOrNull { it.sequenceId }
            ?.let { TrackSignal.Latest(it, elapsedOf(it)) }
        _uiState.update { state ->
            val latest = panic
                ?.takeIf {
                    when (PanicAcknowledgement.answerOf(it.sequenceId, state.panicAcks, state.panicStatuses)) {
                        PanicAnswer.UNANSWERED -> true
                        PanicAnswer.ACKNOWLEDGED -> panicWithinCap
                        PanicAnswer.RESOLVED -> false
                    }
                }
                ?: newest
            val signal = when {
                state.viewsResolved && state.selectedView == null -> TrackSignal.NoBand
                latest != null -> TrackSignal.Latest(latest, elapsedOf(latest))
                !alertsLoaded -> TrackSignal.Loading
                alertsFailed -> TrackSignal.Unavailable
                else -> TrackSignal.None
            }
            val focus = state.focusedSignal?.takeIf {
                latest != null && it.sequenceId == latest.sequenceId && it.deviceId == latest.deviceId
            }
            state.copy(signal = signal, focusedSignal = focus, lastCheckIn = lastCheckIn)
        }
    }

    /**
     * [pinSource]'s newest alert that is neither a tracking update nor a low
     * battery, if it is a panic (see [TrackUiState.bandPanic]). A low-battery
     * alert never ends a panic (2026-12-11): a band running flat mid-panic
     * must not take the red ring, the stub or "View incident" off it. A
     * check-in still does.
     */
    private fun latestPanic(): Alert? =
        pinSource
            .filter { it.alertType() != AlertType.TRACKING_UPDATE && it.alertType() != AlertType.LOW_BATTERY }
            .maxByOrNull { it.sequenceId }
            ?.takeIf { it.alertType() == AlertType.PANIC }

    /** How long ago [alert] was, by the injected clock; null when its timestamp is unreadable. */
    private fun elapsedOf(alert: Alert): Elapsed? =
        BandStatus.parseIsoUtcMillis(alert.timestamp)
            ?.let { BandStatus.elapsedSince(it, clock.nowMillis()) }

    /**
     * Derives [TrackUiState.isOnline], [TrackUiState.elapsed] and the age of
     * [TrackUiState.signal] from the clock.
     *
     * A band with no readable report time - never reported, or a timestamp
     * that could not be parsed - clears both rather than leaving the previous
     * report's freshness on screen ([BandReport.isReporting]). "We cannot say
     * how fresh this is" has to be distinguishable from "it is fresh".
     */
    private fun recomputeStaleness() {
        val now = clock.nowMillis()

        _uiState.update {
            it.copy(
                isOnline = band.isReporting(now),
                elapsed = band.elapsed(now),
                // An open pin label ages on the same tick.
                pinLabel = it.pinLabel?.let { open -> open.copy(elapsed = elapsedOf(open.pin.alert)) },
                // The map closes on its own once a panic or a tracking
                // session is over.
                trackingActive = latestAlert?.alertType() == AlertType.TRACKING_UPDATE &&
                    isRecent(latestAlert, now),
                panicActive = isRecent(it.bandPanic, now),
                // An acknowledged panic's amber ends on the same tick.
                panicWithinCap = isWithin(it.bandPanic, now, acknowledgedCapMs),
                // The face pin's "Last seen" ages, and turns stale, on the same tick.
                locatedElapsed = it.located?.let(::elapsedOf),
                locatedStale = it.located != null && !isWithin(it.located, now, staleAfterMs)
            )
        }
        // The stub ages on the same tick.
        recomputeSignal()
    }

    /**
     * Whether [alert] is under [ACTIVE_WINDOW_MS] old. A time ahead of the
     * phone's counts as recent (the band's clock can run ahead); an unreadable
     * one does not.
     */
    private fun isRecent(alert: Alert?, now: Long): Boolean = isWithin(alert, now, ACTIVE_WINDOW_MS)

    /** Whether [alert] is under [windowMs] old, on [isRecent]'s rules. */
    private fun isWithin(alert: Alert?, now: Long, windowMs: Long): Boolean {
        val at = alert?.let { BandStatus.parseIsoUtcMillis(it.timestamp) } ?: return false
        return now - at < windowMs
    }

    /**
     * A failure with a position on screen is a notice; a failure with nothing
     * on screen is the error state, because there the user has no other signal
     * that anything went wrong. Same split as the alert screens.
     */
    private suspend fun reportFailure(error: Throwable) {
        val message = messageFor(error)
        if (AlertError.endsAccess(error)) {
            // Not this account's band to see any more: the retained position,
            // battery, pins and panic go with it rather than staying as "last known".
            band = BandReport.NONE
            latestAlert = null
            pinSource = emptyList()
            alertsFailed = true
            _uiState.update {
                it.copy(
                    isLoading = false,
                    hasReported = false,
                    location = null,
                    battery = null,
                    isOnline = false,
                    elapsed = null,
                    errorMessage = message,
                    alertPins = emptyList(),
                    pinLabel = null,
                    bandPanic = null,
                    trackingActive = false,
                    panicActive = false,
                    panicWithinCap = false,
                    focusedSignal = null,
                    located = null,
                    locatedLoaded = false,
                    locatedElapsed = null,
                    locatedStale = false
                )
            }
            recomputeSignal()
            return
        }
        val hasContent = _uiState.value.location != null

        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = if (hasContent) null else message
            )
        }

        if (hasContent) _events.send(TrackEvent.ShowMessage(message))
    }

    /**
     * Wording for each [AlertError], reusing the alert screens' typed errors and
     * mapping them here rather than in the repository.
     *
     * Kept in Kotlin rather than `strings.xml` for the reason every other
     * ViewModel does it: a ViewModel holds no Context. Nothing here repeats a
     * Firebase message - [AlertError] carries none.
     */
    private fun messageFor(error: Throwable): String = when (error) {
        AlertError.Network -> MSG_NETWORK
        AlertError.PermissionDenied -> MSG_PERMISSION_DENIED
        AlertError.NotSignedIn -> MSG_NOT_SIGNED_IN
        AlertError.ParseFailure -> MSG_UNREADABLE
        AlertError.NoBand -> MSG_NO_BAND
        else -> MSG_LOAD_FAILED
    }

    private fun circleMessageFor(error: Throwable): String = when (error) {
        CircleError.NotSignedIn -> MSG_NOT_SIGNED_IN
        CircleError.NotMember, CircleError.PermissionDenied -> MSG_CIRCLE_NOT_MEMBER
        else -> MSG_CIRCLE_NETWORK
    }

    companion object {
        /**
         * How often staleness is recomputed. Well under
         * [BandStatus.ONLINE_THRESHOLD_MS] so the badge turns over promptly,
         * and far too cheap to matter: it reads the clock and copies a state
         * object, with no database traffic.
         */
        const val TICK_INTERVAL_MS = 30_000L

        const val MSG_LOAD_FAILED = "Couldn't load your band's location."
        const val MSG_NETWORK = "Couldn't reach your band. Check your connection."
        const val MSG_PERMISSION_DENIED = "You don't have access to this band's location."
        const val MSG_NOT_SIGNED_IN = "Please sign in again to see your band's location."
        const val MSG_UNREADABLE = "Your band sent a position we couldn't read."
        /** No own band and no Circle guarded, so there is no band to read. */
        const val MSG_NO_BAND = "No band to show yet. Pair your band, or join the Circle of someone you look out for."

        const val MSG_CIRCLE_NOT_MEMBER = "You are no longer a member of this Circle."
        const val MSG_CIRCLE_NETWORK = "Couldn't reach Circle service. Check your connection."

        /** The tapped signal carries no position (the band had no GPS fix). */
        const val MSG_SIGNAL_NO_LOCATION = "The band sent no location with this one."

        /**
         * How long a panic or a tracking update keeps the map open: FR-09's
         * 30 minutes of post-alert tracking.
         */
        const val ACTIVE_WINDOW_MS = 30 * 60 * 1000L

        /**
         * How long an acknowledged panic stays amber, from the panic's own
         * timestamp (2026-12-11): 24 hours, so a panic nobody resolved does
         * not say "someone is on it" for ever. Then the normal rules apply.
         */
        const val ACKNOWLEDGED_CAP_MS = 24 * 60 * 60 * 1000L

        /** The real ticker. A plain loop, so nothing schedules work when unused. */
        private fun defaultStaleTicks(): Flow<Unit> = flow {
            while (true) {
                delay(TICK_INTERVAL_MS)
                emit(Unit)
            }
        }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                TrackViewModel(
                    RepositoryProvider.alertRepository,
                    RepositoryProvider.authRepository,
                    MapLayerPrefs.from(checkNotNull(this[APPLICATION_KEY])),
                    bandSelectionStore = RepositoryProvider.bandSelectionStore,
                    circleRepository = RepositoryProvider.circleRepository,
                    circleSelectionStore = RepositoryProvider.circleSelectionStore,
                    bandRepository = RepositoryProvider.bandRepository,
                    contactPromptPrefs = ContactPromptPrefs.from(checkNotNull(this[APPLICATION_KEY]))
                )
            }
        }
    }
}
