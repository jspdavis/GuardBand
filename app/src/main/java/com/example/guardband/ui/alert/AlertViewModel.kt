package com.example.guardband.ui.alert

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
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertHistory
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.GeocoderPlaceRepository
import com.example.guardband.data.repository.PlaceLookup
import com.example.guardband.data.repository.PlaceRepository
import com.example.guardband.ui.track.Clock
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The band's ongoing status and its incident history, observed live for as
 * long as the ViewModel lives.
 *
 * **One instance serves two screens.** It is scoped to the Home host, and
 * both the Track tab's recent-alerts panel and the Alert history screen get
 * it with `activityViewModels { AlertViewModel.Factory }`. So there is one
 * subscription to the history window, not one per screen: the panel reads
 * [AlertUiState.recent] and the history screen [AlertUiState.history], both
 * cut from the same emission. The Device tab (2026-10-27) reads the same
 * instance for the band's status, battery and last alert
 * ([AlertUiState.newestReport], [AlertUiState.latest]), so it adds no
 * listener either. The subscriptions end when the host's
 * ViewModelStore is cleared, which cancels the repository's `callbackFlow`s
 * and their `awaitClose` removes the listeners.
 *
 * **The alerts come from [AlertRepository.observeAlerts]** (2026-12-11): the
 * newest [AlertRepository.DEFAULT_HISTORY_WINDOW] panics, check-ins and
 * low-battery alerts, with no tracking update counted against the window,
 * so a panic stays on screen however long the band tracks after it. (D3's
 * raw window lost it after about 8 minutes of 5 s tracking.) The latest card
 * is the newest of them (D2), not `devices/{id}/latest`, because `latest` is
 * overwritten by every payload including a TRACKING_UPDATE - so the card
 * would otherwise read "Location update" while a panic sat one row below it.
 *
 * **[AlertUiState.newestReport] comes from `latest`** (2026-12-11), the
 * band's newest message of any type, because the alerts no longer hold
 * tracking updates. The SDK serves it from the same subscription as Track's
 * own `latest` listener, so it costs nothing on the wire.
 *
 * D1 still drops tracking updates here too, as a guard; nothing caps the
 * list (MAX_HISTORY is unused since 2026-11-05).
 *
 * A failed read keeps the last good data on screen and reports it as an event;
 * only a failure with nothing to fall back to becomes the error state. **Except
 * a lost read** ([AlertError.endsAccess]: refused by the rules, or no band any
 * more), which clears everything, so a guardian removed from a Circle is never
 * left with its band's alerts (2026-12-07).
 *
 * **Place names fill in after the list** ([AlertUiState.placeNames]). Each
 * shown alert's location is looked up once per rounded point
 * ([AlertPlaces.keyOf], about 11 m), newest first, one at a time, and kept
 * for the life of this ViewModel (memory only: nothing about a location is
 * written to the phone). A point with no name is not asked again; one the
 * service could not answer (offline) is asked again on a later emission, but
 * not within [PLACE_RETRY_MS]. Rows show coordinates until then.
 *
 * **"5 min ago" moves on by itself.** [AlertUiState.nowMillis] is set on
 * every read and on every one of [ticks], so the rows' times and the day
 * headings age while the band is quiet, as Track's check-in pill does.
 *
 * @param ticks fires the time recompute. Empty by default, so a test never
 * holds an endless `delay`; [Factory] passes the real one, every
 * [TICK_INTERVAL_MS].
 */
class AlertViewModel(
    private val alertRepository: AlertRepository,
    private val placeRepository: PlaceRepository = PlaceRepository.NONE,
    private val clock: Clock = Clock.SYSTEM,
    private val ticks: Flow<Unit> = emptyFlow(),
    private val circleRepository: CircleRepository? = null,
    private val authRepository: AuthRepository? = null
) : ViewModel() {

    /** The account's Circles, for who is looking at the band (the status menu). */
    private var circles: List<Circle> = emptyList()

    private val _uiState = MutableStateFlow(AlertUiState())
    val uiState: StateFlow<AlertUiState> = _uiState.asStateFlow()

    private val _events = Channel<AlertEvent>(Channel.BUFFERED)
    val events: Flow<AlertEvent> = _events.receiveAsFlow()

    /** The live subscriptions, cancelled and replaced on retry. */
    private var observeJob: Job? = null
    private var observeLatestJob: Job? = null
    private var observeStatusesJob: Job? = null

    /** The last alerts read, for the empty state when `latest` arrives after them. */
    private var lastHistory: AlertHistory? = null

    /** Place keys asked about, or being asked about; never asked twice. */
    private val placesRequested = mutableSetOf<String>()

    /** When a point the service could not answer may be asked again. */
    private val placeRetryAt = mutableMapOf<String, Long>()

    init {
        observeHistory()
        viewModelScope.launch {
            ticks.collect { _uiState.update { it.copy(nowMillis = clock.nowMillis()) } }
        }
        circleRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeMyCircles().collect { result ->
                    result.getOrNull()?.let { circles = it; updateViewer() }
                }
            }
        }
    }

    /** The viewer of the band on screen: its alerts carry its id. */
    private fun updateViewer() {
        val state = _uiState.value
        val band = (state.latest ?: state.newestReport ?: state.history.firstOrNull())?.deviceId
        val viewer = PanicChoices.viewerOf(authRepository?.currentUser()?.id, PanicChoices.circleOf(band, circles))
        if (viewer != state.viewer) _uiState.update { it.copy(viewer = viewer) }
    }

    /**
     * The status menu's Acknowledge (Batch C1): the account's acknowledgement
     * of the panic, which stops the primary guardians' alarms when it is a
     * primary's, and shows "<name> is on it". Not a status write.
     */
    fun onAcknowledgePanic(sequenceId: Long) {
        viewModelScope.launch {
            alertRepository.acknowledgePanic(sequenceId)
                .onFailure { _events.send(AlertEvent.ShowMessage(MSG_ACK_FAILED)) }
        }
    }

    /** A status menu entry ([PanicChoices]) for the panic numbered [sequenceId]. */
    fun onStatusChoice(sequenceId: Long, choice: StatusChoice) {
        when (choice) {
            StatusChoice.ACTIVE -> onUpdateStatus(sequenceId, AlertStatus.ACTIVE)
            StatusChoice.ACKNOWLEDGE -> onAcknowledgePanic(sequenceId)
            StatusChoice.RESOLVE -> onUpdateStatus(sequenceId, AlertStatus.RESOLVED)
        }
    }

    /**
     * Re-subscribes after a failure.
     *
     * Cancelling [observeJob] cancels the repository's `callbackFlow`, whose
     * `awaitClose` removes the Realtime Database listener, so a retry replaces
     * the listener instead of stacking a second one on top of it.
     */
    fun onRetryClicked() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        observeHistory()
    }


    fun onAcknowledge(sequenceId: Long) {
        onUpdateStatus(sequenceId, AlertStatus.ACKNOWLEDGED)
    }

    fun onResolve(sequenceId: Long) {
        onUpdateStatus(sequenceId, AlertStatus.RESOLVED)
    }

    fun onUpdateStatus(sequenceId: Long, status: AlertStatus) {
        viewModelScope.launch {
            alertRepository.updateStatus(sequenceId, status)
                .onFailure {
                    _events.send(AlertEvent.ShowMessage(MSG_STATUS_UPDATE_FAILED))
                }
        }
    }

    private fun observeHistory() {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            alertRepository.observeAlerts(AlertRepository.DEFAULT_HISTORY_WINDOW)
                .collect { result ->
                    result
                        .onSuccess { history -> render(history) }
                        .onFailure { error -> reportFailure(error) }
                }
        }

        observeLatestJob?.cancel()
        observeLatestJob = viewModelScope.launch {
            alertRepository.observeLatestAlert().collect { result ->
                result
                    .onSuccess { report -> renderNewestReport(report) }
                    .onFailure { error ->
                        // A lost read clears everything, as the alerts' does
                        // (the two fail together, and clearing twice is
                        // harmless). Any other failure keeps the last report,
                        // and the alerts' read is the one that says so.
                        if (AlertError.endsAccess(error)) reportFailure(error)
                    }
            }
        }

        observeStatusesJob?.cancel()
        observeStatusesJob = viewModelScope.launch {
            alertRepository.observePanicRecords()
                .collect { result ->
                    result
                        .onSuccess { records ->
                            _uiState.update {
                                it.copy(
                                    statuses = records.statuses.mapValues { (_, record) -> record.status },
                                    acks = records.acks
                                )
                            }
                        }
                        .onFailure { error ->
                            if (AlertError.endsAccess(error)) {
                                _uiState.update { it.copy(statuses = emptyMap(), acks = emptyMap()) }
                            }
                        }
                }
        }
    }

    private fun render(history: AlertHistory) {
        lastHistory = history
        // D1: drop tracking updates (a guard: the typed read holds none);
        // uncapped so full history logs are viewed.
        val displayable = history.alerts
            .filter { it.alertType() != AlertType.TRACKING_UPDATE }

        _uiState.update {
            it.copy(
                isLoading = false,
                // D2: the newest surviving entry is the current status.
                latest = displayable.firstOrNull(),
                history = displayable,
                recent = displayable.take(RECENT_ALERTS_LIMIT),
                errorMessage = null,
                emptyMessage = emptyMessageFor(history, displayable, it.newestReport),
                nowMillis = clock.nowMillis()
            )
        }
        lookUpPlaces(displayable)
        updateViewer()
    }

    /**
     * `latest`: the band's newest message of any type, tracking included,
     * for the Device tab. The empty state is worked out again, since a band
     * that has sent only tracking updates reads as no alerts until this
     * arrives.
     */
    private fun renderNewestReport(report: Alert?) {
        _uiState.update { state ->
            val history = lastHistory
            state.copy(
                newestReport = report,
                emptyMessage = if (history == null || state.isLoading || state.errorMessage != null) {
                    state.emptyMessage
                } else {
                    emptyMessageFor(history, state.history, report)
                }
            )
        }
        updateViewer()
    }

    /** Asks for the names of [alerts]' points not yet known or asked about, newest first. */
    private fun lookUpPlaces(alerts: List<Alert>) {
        val now = clock.nowMillis()
        val wanted = alerts
            .mapNotNull { it.location }
            .map { AlertPlaces.keyOf(it) to it }
            .distinctBy { it.first }
            .filter { (key, _) -> key !in placesRequested && (placeRetryAt[key] ?: 0L) <= now }
        if (wanted.isEmpty()) return
        wanted.forEach { (key, _) -> placesRequested += key }

        viewModelScope.launch {
            for ((key, location) in wanted) {
                val lookup = placeRepository.placeAt(
                    AlertPlaces.rounded(location.lat),
                    AlertPlaces.rounded(location.lng)
                )
                when (lookup) {
                    is PlaceLookup.Found -> AlertPlaces.label(lookup.place)?.let { name ->
                        _uiState.update { it.copy(placeNames = it.placeNames + (key to name)) }
                    }
                    // No name will come: the row keeps its coordinates for good.
                    PlaceLookup.NotFound -> Unit
                    PlaceLookup.Unavailable -> {
                        placesRequested -= key
                        placeRetryAt[key] = clock.nowMillis() + PLACE_RETRY_MS
                    }
                }
            }
        }
    }

    /**
     * Why there is nothing to show.
     *
     * The three cases read identically as an empty list but mean different
     * things to someone wondering whether their band is working, which is why
     * [AlertHistory] carries its counts.
     */
    private fun emptyMessageFor(
        history: AlertHistory,
        displayable: List<Alert>,
        newestReport: Alert?
    ): String? = when {
        displayable.isNotEmpty() -> null
        // The typed read holds no tracking update, so a band that has sent
        // only those reads as empty; `latest` says it has sent something.
        history.rawCount == 0 && newestReport != null -> MSG_EMPTY_ONLY_TRACKING
        history.rawCount == 0 -> MSG_EMPTY_NO_ALERTS
        history.malformedCount == history.rawCount -> MSG_EMPTY_UNREADABLE
        else -> MSG_EMPTY_ONLY_TRACKING
    }

    /**
     * A failure with content on screen is a notice; a failure with nothing on
     * screen is the error state, because there the user has no other signal
     * that anything went wrong.
     */
    private suspend fun reportFailure(error: Throwable) {
        val message = messageFor(error)
        if (AlertError.endsAccess(error)) {
            // The band is no longer this account's to see (removed from its
            // Circle, the Circle deleted, no band left): everything read from
            // it goes, with no notice on top. Keeping it is what left a removed
            // guardian with the band's alerts, and Track's pins and map, after
            // the removal (2026-12-07).
            placesRequested.clear()
            placeRetryAt.clear()
            lastHistory = null
            _uiState.update {
                it.copy(
                    isLoading = false,
                    latest = null,
                    history = emptyList(),
                    recent = emptyList(),
                    newestReport = null,
                    statuses = emptyMap(),
                    placeNames = emptyMap(),
                    errorMessage = message,
                    emptyMessage = null
                )
            }
            return
        }
        val hasContent = _uiState.value.history.isNotEmpty()

        _uiState.update {
            it.copy(
                isLoading = false,
                errorMessage = if (hasContent) null else message,
                emptyMessage = null
            )
        }

        if (hasContent) _events.send(AlertEvent.ShowMessage(message))
    }

    /**
     * Wording for each [AlertError].
     *
     * Kept in Kotlin rather than `strings.xml` for the reason the other
     * ViewModels do it: a ViewModel holds no Context. Nothing here repeats a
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

    companion object {
        /** D3's display cap, applied after tracking updates are dropped. */
        const val MAX_HISTORY = 50

        /**
         * How many of the newest displayable alerts the Track tab's panel
         * shows. Small on purpose: the panel sits over the map, and the full
         * list is one tap away.
         */
        const val RECENT_ALERTS_LIMIT = 3

        /**
         * How long a point the geocoder could not answer waits before it is
         * asked again. A walking band emits every few seconds; offline, that
         * would otherwise be a lookup per emission.
         */
        const val PLACE_RETRY_MS = 60_000L

        /**
         * How often the rows' times are recomputed. "5 min ago" is shown to
         * the minute, and this only reads the clock and copies the state.
         */
        const val TICK_INTERVAL_MS = 30_000L

        const val MSG_LOAD_FAILED = "Couldn't load alerts from your band."
        const val MSG_NETWORK = "Couldn't reach your band. Check your connection."
        const val MSG_PERMISSION_DENIED = "You don't have access to this band's alerts."
        const val MSG_NOT_SIGNED_IN = "Please sign in again to see your band's alerts."
        const val MSG_UNREADABLE = "Your band sent something we couldn't read."
        /** No own band and no Circle guarded (or the last one just left). */
        const val MSG_NO_BAND = "No band is linked to your account yet."

        const val MSG_EMPTY_NO_ALERTS = "No alerts from your band yet."
        const val MSG_EMPTY_ONLY_TRACKING =
            "No incidents recently — your band has only been sending location updates."
        const val MSG_EMPTY_UNREADABLE = "Your band's recent alerts couldn't be read."
        const val MSG_STATUS_UPDATE_FAILED = "Couldn't update incident status. Check your connection."
        const val MSG_ACK_FAILED = "Couldn't acknowledge. Check your connection."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AlertViewModel(
                    RepositoryProvider.alertRepository,
                    GeocoderPlaceRepository(checkNotNull(this[APPLICATION_KEY])),
                    ticks = everyTick(),
                    circleRepository = RepositoryProvider.circleRepository,
                    authRepository = RepositoryProvider.authRepository
                )
            }
        }

        /** The real ticker. A plain loop, so nothing schedules work when unused. */
        private fun everyTick(): Flow<Unit> = flow {
            while (true) {
                delay(TICK_INTERVAL_MS)
                emit(Unit)
            }
        }
    }
}
