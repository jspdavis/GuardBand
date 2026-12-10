package com.example.guardband.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.ui.invite.InviteShareText
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.Clock
import com.example.guardband.utils.PersonNames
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
 * The Circle half of the Safety tab (2026-12-10), which replaced Manage
 * Circle: for a wearer, "People who watch over you" (each guardian with a
 * Primary switch and Remove) with the invite controls (create on a tap,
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
 * Nothing here logs a uid, a name, a number or a code.
 */
class SafetyCircleViewModel(
    private val circleRepository: CircleRepository,
    private val authRepository: AuthRepository,
    private val clock: Clock = Clock.SYSTEM,
    private val ticks: Flow<Unit> = defaultTicks()
) : ViewModel() {

    private val _uiState = MutableStateFlow(SafetyCircleUiState(nowMillis = clock.nowMillis()))
    val uiState: StateFlow<SafetyCircleUiState> = _uiState.asStateFlow()

    private val _events = Channel<SafetyCircleEvent>(Channel.BUFFERED)
    val events: Flow<SafetyCircleEvent> = _events.receiveAsFlow()

    private var membersJob: Job? = null
    private var membersCircleId: String? = null

    init {
        observeCircles()
        viewModelScope.launch {
            ticks.collect { _uiState.update { it.copy(nowMillis = clock.nowMillis()) } }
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
                val own = circles.firstOrNull { myUid != null && it.ownerUid == myUid }
                val guarded = circles.filter { c -> c.ownerUid != myUid }
                val labels = PersonNames.shortLabels(guarded.map { it.ownerName })
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        ownCircle = own,
                        guarded = guarded,
                        guardedRows = guarded.mapIndexed { i, c ->
                            GuardedRow(c.id, labels[i], myUid != null && myUid in c.primaryUids)
                        },
                        watchers = if (own == null) emptyList() else it.watchers
                    )
                }
                observeMembers(own?.id)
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
                    .onSuccess { members -> _uiState.update { it.copy(watchers = rowsOf(members), membersFailed = false) } }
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
                name = member.displayName,
                face = BandMarkerFace.ofMember(member.displayName, null, member.photoUrl),
                isPrimary = member.isPrimary,
                primaryEnabled = member.isPrimary || !full
            )
        }
    }

    // ── Watchers ──────────────────────────────────────────────────────────────

    /**
     * The Primary switch. Turning one on when three are primary is refused
     * with the reason (the switch is off anyway); the record's change brings
     * the switch to its stored position either way.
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

    // ── People you look out for (a guardian's side) ──────────────────────────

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
     * The guardians who shared a number with the wearer, to pick one as a
     * texted contact. The pick is a copy: nothing links the contact to the
     * guardian afterwards (the tab says so).
     */
    fun onAddFromCircleClicked() {
        val state = _uiState.value
        val circle = state.ownCircle ?: return
        if (state.isMutating) return
        val names = state.watchers.associate { it.uid to it.name }
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            val result = circleRepository.sharedPhones(circle.id)
            _uiState.update { it.copy(isMutating = false) }
            result
                .onSuccess { phones ->
                    val candidates = phones.mapNotNull { (uid, phone) ->
                        val name = names[uid] ?: return@mapNotNull null // left, or not a guardian
                        CircleCandidate(uid, name, phone)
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
        private const val PRIMARY_MAX = 3

        // DESIGN: Jul (wording)
        const val MSG_PRIMARY_FULL = "You have 3 primary guardians. Turn one off to choose another."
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
                SafetyCircleViewModel(RepositoryProvider.circleRepository, RepositoryProvider.authRepository)
            }
        }
    }
}
