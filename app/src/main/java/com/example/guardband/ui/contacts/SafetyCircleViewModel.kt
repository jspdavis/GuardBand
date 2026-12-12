package com.example.guardband.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.AlertError
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.GeocoderPlaceRepository
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.PlaceLookup
import com.example.guardband.data.repository.PlaceRepository
import com.example.guardband.ui.alert.AlertPlaces
import com.example.guardband.ui.invite.InviteShareText
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.BandReport
import com.example.guardband.ui.track.Clock
import com.example.guardband.utils.PersonNames
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Circle half of the Safety tab (2026-12-10), which replaced Manage
 * Circle: for a wearer, the Circles section (each guardian with a
 * badge, Make primary or Remove primary status, and Remove from circle
 * in its dialog) with the invite controls (create on a tap,
 * share, copy, regenerate, revoke), and "Add from your Circle" for the
 * texted list; the Circles the account guards, for "People you look out
 * for" (B6).
 *
 * **Only the owner manages its Circle**, as before: every action here acts
 * on the Circle whose `ownerUid` is the account, and the rules check the
 * same. There is no Delete Circle (one Circle per band: pairing another
 * band ends it, and the Home gate makes a missing one again).
 *
 * **Primary guardians** (at most three, nobody by default) are read from
 * the Circle record ([CircleMember.isPrimary]); a guardian dropping its own
 * slot shows here as the record changes.
 *
 * Fragment-scoped: its two listeners (the account's Circles and the own
 * Circle's members) end with the tab's view model, at Log Out.
 *
 * **The Watching cards (Stitch safety_watching, 2026-12-12)** show each
 * guarded wearer's photo, read once from that Circle's members, and what
 * the band last reported (place, how long ago, battery, a Reporting dot),
 * from one `devices/{band}/latest` listener per guarded band. **Those
 * listeners run only while the Watching section is on screen**
 * ([setWatchingVisible]); hidden, the cards keep their last values and
 * nothing listens. A read that says access ended
 * ([AlertError.endsAccess]) clears that band's values at once. An alert's
 * position is named through [placeRepository] (the geocoder the Privacy
 * Notice already covers for alert positions); a tracking position never is.
 *
 * Nothing here logs a uid, a name, a number or a code.
 */
class SafetyCircleViewModel(
    private val circleRepository: CircleRepository,
    private val authRepository: AuthRepository,
    private val clock: Clock = Clock.SYSTEM,
    private val ticks: Flow<Unit> = defaultTicks(),
    /** Reads one named band; null reads none (the Watching cards show no band strip). */
    private val alertsFor: ((String) -> AlertRepository)? = null,
    private val placeRepository: PlaceRepository = PlaceRepository.NONE
) : ViewModel() {

    private val _uiState = MutableStateFlow(SafetyCircleUiState(nowMillis = clock.nowMillis()))
    val uiState: StateFlow<SafetyCircleUiState> = _uiState.asStateFlow()

    private val _events = Channel<SafetyCircleEvent>(Channel.BUFFERED)
    val events: Flow<SafetyCircleEvent> = _events.receiveAsFlow()

    private var membersJob: Job? = null
    private var membersCircleId: String? = null

    // The Watching cards (2026-12-12).
    private var myUid: String? = null
    private var guardedCircles: List<Circle> = emptyList()
    private var guardedLabels: List<String> = emptyList()
    /** The wearer's face by Circle id, once its members were read. */
    private val wearerFaces = mutableMapOf<String, BandMarkerFace>()
    private val facesRequested = mutableSetOf<String>()
    /** What each guarded band last reported, by band id. */
    private val bandReports = mutableMapOf<String, BandReport>()
    private val bandJobs = mutableMapOf<String, Job>()
    private var watchingVisible = false
    /** Short place names by [AlertPlaces.keyOf], memory only. */
    private val placeNames = mutableMapOf<String, String>()
    private val placesRequested = mutableSetOf<String>()
    private val placeRetryAt = mutableMapOf<String, Long>()

    init {
        observeCircles()
        viewModelScope.launch {
            ticks.collect {
                val now = clock.nowMillis()
                _uiState.update { it.copy(nowMillis = now, guardedRows = guardedRowsAt(now)) }
            }
        }
    }

    // ── Reads ─────────────────────────────────────────────────────────────────

    private fun observeCircles() {
        viewModelScope.launch {
            circleRepository.observeMyCircles().collect { result ->
                val circles = result.getOrNull() ?: run {
                    _uiState.update { it.copy(isLoading = false) }
                    return@collect
                }
                val myUid = authRepository.currentUser()?.id
                this@SafetyCircleViewModel.myUid = myUid
                val own = circles.firstOrNull { myUid != null && it.ownerUid == myUid }
                val guarded = circles.filter { c -> c.ownerUid != myUid }
                guardedCircles = guarded
                guardedLabels = PersonNames.shortLabels(guarded.map { it.ownerName }, guarded.map { it.ownerNickname })
                syncBandListeners()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        ownCircle = own,
                        guarded = guarded,
                        guardedRows = guardedRowsAt(it.nowMillis),
                        watchers = if (own == null) emptyList() else it.watchers,
                        wearer = if (own == null) null else it.wearer
                    )
                }
                observeMembers(own?.id)
                readWearerFaces()
            }
        }
    }

    private fun observeMembers(circleId: String?) {
        if (circleId == membersCircleId) return
        membersJob?.cancel()
        membersCircleId = circleId
        if (circleId == null) return
        membersJob = viewModelScope.launch {
            circleRepository.observeCircleMembers(circleId).collect { result ->
                result
                    .onSuccess { members ->
                        _uiState.update {
                            it.copy(watchers = rowsOf(members), wearer = wearerRowOf(members), membersFailed = false)
                        }
                    }
                    .onFailure { _uiState.update { it.copy(membersFailed = true) } }
            }
        }
    }

    private fun rowsOf(members: List<CircleMember>): List<WatcherRow> {
        val guardians = members.filter { it.role == CircleRole.GUARDIAN }
        val full = guardians.count { it.isPrimary } >= PRIMARY_MAX
        return guardians.map { member ->
            WatcherRow(
                uid = member.uid,
                name = member.shownName,
                face = BandMarkerFace.ofMember(member.displayName, null, member.photoUrl),
                isPrimary = member.isPrimary,
                primaryEnabled = member.isPrimary || !full
            )
        }
    }

    /** The wearer's own row, first in the Circles list (Stitch safety_circles, 2026-12-12). */
    private fun wearerRowOf(members: List<CircleMember>): WatcherRow? {
        val wearer = members.firstOrNull { it.role == CircleRole.WEARER } ?: return null
        return WatcherRow(
            uid = wearer.uid,
            name = wearer.shownName,
            face = BandMarkerFace.ofMember(wearer.displayName, null, wearer.photoUrl),
            isPrimary = false,
            primaryEnabled = false,
            isWearer = true
        )
    }

    // ── The Watching cards ───────────────────────────────────────────────────

    /**
     * The Watching section is on screen (or not): the guarded bands are read
     * only while it is. The Fragment calls this on every section change, tab
     * switch and start or stop.
     */
    fun setWatchingVisible(visible: Boolean) {
        if (visible == watchingVisible) return
        watchingVisible = visible
        syncBandListeners()
    }

    private fun guardedRowsAt(now: Long): List<GuardedRow> = guardedCircles.mapIndexed { i, c ->
        GuardedRow(
            circleId = c.id,
            wearerLabel = guardedLabels.getOrElse(i) { "" },
            isPrimary = myUid != null && myUid in c.primaryUids,
            face = wearerFaces[c.id] ?: BandMarkerFace.ofMember(c.ownerName),
            bandId = c.bandId,
            band = c.bandId?.let(bandReports::get)?.let { GuardedBand.of(it, now, placeNames) }
        )
    }

    private fun refreshGuarded() {
        _uiState.update { it.copy(guardedRows = guardedRowsAt(it.nowMillis)) }
    }

    /**
     * One read of each guarded Circle's members, for the wearer's photo. A
     * failed or slow read is tried again on the next change of Circles.
     */
    private fun readWearerFaces() {
        for (circle in guardedCircles) {
            if (!facesRequested.add(circle.id)) continue
            viewModelScope.launch {
                val members = withTimeoutOrNull(FACE_READ_TIMEOUT_MS) {
                    circleRepository.observeCircleMembers(circle.id).first()
                }?.getOrNull()
                if (members == null) {
                    facesRequested -= circle.id
                    return@launch
                }
                val wearer = members.firstOrNull { it.role == CircleRole.WEARER } ?: return@launch
                wearerFaces[circle.id] = BandMarkerFace.ofMember(wearer.displayName, null, wearer.photoUrl)
                refreshGuarded()
            }
        }
    }

    /**
     * One `latest` listener per guarded band while Watching shows, none
     * otherwise. A band no longer guarded loses its listener and its values.
     */
    private fun syncBandListeners() {
        val read = alertsFor
        val guardedBands = guardedCircles.mapNotNull { it.bandId }.toSet()
        val wanted = if (watchingVisible && read != null) guardedBands else emptySet()
        (bandJobs.keys - wanted).forEach { bandJobs.remove(it)?.cancel() }
        bandReports.keys.retainAll(guardedBands)
        wearerFaces.keys.retainAll(guardedCircles.map { it.id }.toSet())
        if (read == null) return
        for (band in wanted - bandJobs.keys) {
            bandJobs[band] = viewModelScope.launch {
                read(band).observeLatestAlert().collect { result ->
                    result
                        .onSuccess { latest ->
                            val report = (bandReports[band] ?: BandReport.NONE).after(latest)
                            bandReports[band] = report
                            lookUpPlace(report)
                            refreshGuarded()
                        }
                        .onFailure { error ->
                            // Any other failure keeps the last good values.
                            if (AlertError.endsAccess(error) && bandReports.remove(band) != null) refreshGuarded()
                        }
                }
            }
        }
    }

    /** Names an alert's position once (a tracking position never). */
    private fun lookUpPlace(report: BandReport) {
        val location = report.location ?: return
        if (report.locationFromTracking) return
        val key = AlertPlaces.keyOf(location)
        if (key in placeNames || key in placesRequested) return
        if ((placeRetryAt[key] ?: 0L) > clock.nowMillis()) return
        placesRequested += key
        viewModelScope.launch {
            val lookup = placeRepository.placeAt(AlertPlaces.rounded(location.lat), AlertPlaces.rounded(location.lng))
            when (lookup) {
                is PlaceLookup.Found -> AlertPlaces.shortLabel(lookup.place)?.let {
                    placeNames[key] = it
                    refreshGuarded()
                }
                PlaceLookup.NotFound -> Unit
                PlaceLookup.Unavailable -> {
                    placesRequested -= key
                    placeRetryAt[key] = clock.nowMillis() + PLACE_RETRY_MS
                }
            }
        }
    }

    // ── Watchers ──────────────────────────────────────────────────────────────

    /**
     * Make primary or Remove primary status (the member dialog; a switch on
     * the row until 2026-12-12). Making a fourth primary is refused with the
     * reason (the button is off anyway); the record's change brings the row
     * to its stored value either way.
     */
    fun onPrimaryToggled(uid: String, primary: Boolean) {
        val state = _uiState.value
        val circle = state.ownCircle ?: return
        val row = state.watchers.firstOrNull { it.uid == uid } ?: return
        if (row.isPrimary == primary || state.isMutating) return
        if (primary && state.primaryFull) {
            _events.trySend(SafetyCircleEvent.ShowMessage(MSG_PRIMARY_FULL))
            return
        }
        mutate({ circleRepository.setPrimary(circle.id, uid, primary) }, success = null)
    }

    /** After the remove confirmation: the guardian loses the band, its slot and its shared number. */
    fun onRemoveWatcherConfirmed(uid: String) {
        val circle = _uiState.value.ownCircle ?: return
        mutate({ circleRepository.removeMember(circle.id, uid) }, success = MSG_MEMBER_REMOVED)
    }

    // ── Watching (a guardian's side) ──────────────────────────

    /**
     * After the leave confirmation: the account stops seeing that wearer's
     * band, and its shared number and primary slot there go in the same write.
     */
    fun onLeaveConfirmed(circleId: String) {
        if (_uiState.value.guardedRows.none { it.circleId == circleId }) return
        mutate({ circleRepository.leaveCircle(circleId) }, success = MSG_LEFT_CIRCLE)
    }

    /** "Stop being primary": a guardian may drop its own slot; only the wearer can give one. */
    fun onStepDownClicked(circleId: String) {
        val row = _uiState.value.guardedRows.firstOrNull { it.circleId == circleId } ?: return
        if (!row.isPrimary) return
        mutate({ circleRepository.stepDownAsPrimary(circleId) }, success = MSG_STEPPED_DOWN)
    }

    // ── Invite ────────────────────────────────────────────────────────────────

    /** "Create invite": the only way a code is made (never just because the tab opened). */
    fun onCreateInviteClicked() = makeInvite(success = null)

    fun onRegenerateInviteClicked() = makeInvite(success = MSG_CODE_REGENERATED)

    private fun makeInvite(success: String?) {
        val circle = _uiState.value.ownCircle ?: return
        mutate({ circleRepository.regenerateInviteCode(circle.id) }, success)
    }

    fun onRevokeInviteClicked() {
        val circle = _uiState.value.ownCircle ?: return
        if (circle.inviteCode.isBlank()) return
        mutate({ circleRepository.revokeInvite(circle.id) }, success = MSG_CODE_REVOKED)
    }

    fun onShareInviteClicked() {
        val live = _uiState.value.invite as? InviteState.Live ?: return
        _events.trySend(SafetyCircleEvent.ShareInvite(InviteShareText.forCode(live.code)))
    }

    fun onCopyInviteClicked() {
        val live = _uiState.value.invite as? InviteState.Live ?: return
        _events.trySend(SafetyCircleEvent.CopyInvite(InviteCode.display(live.code)))
    }

    // ── Add from your Circle ─────────────────────────────────────────────────

    /**
     * The guardians who shared a number with the wearer, to pick some as
     * texted contacts. A pick is a copy: nothing links the contact to the
     * guardian afterwards (the tab says so).
     */
    fun onAddFromCircleClicked() {
        val state = _uiState.value
        val circle = state.ownCircle ?: return
        if (state.isMutating) return
        val members = state.watchers.associateBy { it.uid }
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            val result = circleRepository.sharedPhones(circle.id)
            _uiState.update { it.copy(isMutating = false) }
            result
                .onSuccess { phones ->
                    val candidates = phones.mapNotNull { (uid, phone) ->
                        val member = members[uid] ?: return@mapNotNull null // left, or not a guardian
                        CircleCandidate(uid, member.name, phone, member.face)
                    }.sortedBy { it.name.lowercase() }
                    _events.send(
                        if (candidates.isEmpty()) SafetyCircleEvent.ShowMessage(MSG_NO_SHARED_NUMBERS)
                        else SafetyCircleEvent.PickFromCircle(candidates)
                    )
                }
                .onFailure { _events.send(SafetyCircleEvent.ShowMessage(messageFor(it))) }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun mutate(call: suspend () -> Result<*>, success: String?) {
        if (_uiState.value.isMutating) return
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            val result = call()
            _uiState.update { it.copy(isMutating = false) }
            result
                .onSuccess { success?.let { _events.send(SafetyCircleEvent.ShowMessage(it)) } }
                .onFailure { _events.send(SafetyCircleEvent.ShowMessage(messageFor(it))) }
        }
    }

    private fun messageFor(error: Throwable): String = when (error) {
        CircleError.PrimaryFull -> MSG_PRIMARY_FULL
        CircleError.NotSignedIn -> MSG_NOT_SIGNED_IN
        CircleError.NotMember -> MSG_NOT_A_MEMBER
        CircleError.OwnerCannotLeave -> MSG_OWNER_CANNOT_LEAVE
        CircleError.NotAuthorized, CircleError.PermissionDenied -> MSG_NOT_AUTHORIZED
        CircleError.ClockUnavailable -> MSG_CHECK_CLOCK
        else -> MSG_NETWORK
    }

    companion object {
        const val TICK_INTERVAL_MS = 30_000L
        /** How long the one read of a guarded Circle's members may take. */
        const val FACE_READ_TIMEOUT_MS = 10_000L
        /** When a place name the geocoder could not give is asked for again. */
        const val PLACE_RETRY_MS = 60_000L
        private const val PRIMARY_MAX = 3

        // DESIGN: Jul (wording)
        const val MSG_PRIMARY_FULL = "You have 3 primary guardians. Remove one's primary status to choose another."
        const val MSG_NO_SHARED_NUMBERS = "No one in your Circle has shared a number yet."
        const val MSG_CODE_REGENERATED = "New invitation code made. The old one no longer works."
        const val MSG_CODE_REVOKED = "Invitation code cancelled."
        const val MSG_MEMBER_REMOVED = "Removed from your Circle."
        const val MSG_LEFT_CIRCLE = "You left the Circle."
        const val MSG_STEPPED_DOWN = "You're no longer a primary guardian there."
        const val MSG_NOT_SIGNED_IN = "Please sign in again."
        const val MSG_NOT_A_MEMBER = "You are no longer in that Circle."
        const val MSG_OWNER_CANNOT_LEAVE = "This is your own band's Circle, so you can't leave it."
        const val MSG_NOT_AUTHORIZED = "Only the wearer can do that."
        const val MSG_CHECK_CLOCK = "Couldn't make a code. Check your phone's date and time, then try again."
        const val MSG_NETWORK = "No connection. Check your network and try again."

        private fun defaultTicks(): Flow<Unit> = flow {
            while (true) {
                delay(TICK_INTERVAL_MS)
                emit(Unit)
            }
        }

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SafetyCircleViewModel(
                    RepositoryProvider.circleRepository,
                    RepositoryProvider.authRepository,
                    alertsFor = RepositoryProvider::alertRepositoryFor,
                    placeRepository = GeocoderPlaceRepository(checkNotNull(this[APPLICATION_KEY]))
                )
            }
        }
    }
}
