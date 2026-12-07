package com.example.guardband.ui.circle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.BandReport
import com.example.guardband.ui.track.CircleMemberUi
import com.example.guardband.ui.track.Clock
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
 * ViewModel for [CircleManagementActivity]: Circle metadata, invite code
 * management, member listing, renaming, member removal, leaving (a guardian)
 * and deleting (the owner).
 *
 * **Only the owner manages** (2026-12-07): renaming, removing a member, the
 * invite code (seeing it, sharing it, making a new one) and deleting all
 * check [CircleManagementUiState.isOwner], which is the Circle's `ownerUid`
 * and nothing else. A member's role is not consulted: the rules decide by
 * `ownerUid` too (database-rules.md §12).
 */
class CircleManagementViewModel(
    private val circleId: String,
    private val circleRepository: CircleRepository,
    private val authRepository: AuthRepository,
    private val alertRepositoryForBand: ((String) -> AlertRepository)? = null,
    private val clock: Clock = Clock.SYSTEM,
    private val staleTicks: Flow<Unit> = defaultStaleTicks()
) : ViewModel() {

    private val _uiState = MutableStateFlow(CircleManagementUiState(nowMillis = clock.nowMillis()))
    val uiState: StateFlow<CircleManagementUiState> = _uiState.asStateFlow()

    private val _events = Channel<CircleManagementEvent>(Channel.BUFFERED)
    val events: Flow<CircleManagementEvent> = _events.receiveAsFlow()

    private var circlesJob: Job? = null
    private var membersJob: Job? = null
    private val deviceJobs = mutableMapOf<String, Job>()

    private var rawMembers: List<CircleMember> = emptyList()
    private val bandReports = mutableMapOf<String, BandReport>()
    private val latestAlerts = mutableMapOf<String, Alert?>()
    private var leftOrClosed = false

    init {
        startObserving()
        viewModelScope.launch {
            staleTicks.collect {
                _uiState.update { it.copy(nowMillis = clock.nowMillis()) }
                rebuildMembers()
            }
        }
    }

    fun onRetryClicked() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        startObserving()
    }

    fun onRenameCircle(newName: String) {
        if (!_uiState.value.isOwner) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_NOT_AUTHORIZED))
            return
        }
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_INVALID_NAME))
            return
        }
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            circleRepository.renameCircle(circleId, trimmed).fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            isMutating = false,
                            circle = state.circle?.copy(name = trimmed)
                        )
                    }
                    _events.send(CircleManagementEvent.ShowMessage(MSG_RENAMED))
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(messageFor(err)))
                }
            )
        }
    }

    fun onRegenerateInviteCode() {
        if (!_uiState.value.isOwner) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_NOT_AUTHORIZED))
            return
        }
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            circleRepository.regenerateInviteCode(circleId).fold(
                onSuccess = { newCode ->
                    _uiState.update { state ->
                        state.copy(
                            isMutating = false,
                            circle = state.circle?.copy(inviteCode = newCode)
                        )
                    }
                    _events.send(CircleManagementEvent.ShowMessage(MSG_CODE_REGENERATED))
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(messageFor(err)))
                }
            )
        }
    }

    fun onRemoveMember(memberUid: String) {
        if (!_uiState.value.isOwner) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_NOT_AUTHORIZED))
            return
        }
        val currentUid = authRepository.currentUser()?.id
        if (memberUid == currentUid) return

        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            circleRepository.removeMember(circleId, memberUid).fold(
                onSuccess = {
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(MSG_MEMBER_REMOVED))
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(messageFor(err)))
                }
            )
        }
    }

    fun onLeaveCircle() {
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            circleRepository.leaveCircle(circleId).fold(
                onSuccess = {
                    leftOrClosed = true
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(MSG_LEFT_CIRCLE))
                    _events.send(CircleManagementEvent.Close)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(messageFor(err)))
                }
            )
        }
    }

    /**
     * Delete Circle, step one: the warning that every member loses access
     * ([DeleteStep.WARNING]). Owner only. Nothing is deleted yet.
     */
    fun onDeleteCircleClicked() {
        val state = _uiState.value
        if (!state.isOwner) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_NOT_AUTHORIZED))
            return
        }
        if (state.isMutating || state.circle == null || state.deleteStep != DeleteStep.NONE) return
        _uiState.update { it.copy(deleteStep = DeleteStep.WARNING) }
    }

    /** The warning's Continue: on to the last confirmation ([DeleteStep.FINAL]). Still nothing deleted. */
    fun onDeleteWarningAccepted() {
        if (_uiState.value.deleteStep != DeleteStep.WARNING) return
        _uiState.update { it.copy(deleteStep = DeleteStep.FINAL) }
    }

    /** The last dialog's Delete: **the only thing that deletes**, and only from [DeleteStep.FINAL]. */
    fun onDeleteConfirmed() {
        if (_uiState.value.deleteStep != DeleteStep.FINAL) return
        _uiState.update { it.copy(deleteStep = DeleteStep.NONE) }
        deleteCircle()
    }

    /**
     * A delete dialog closed: Cancel, Back, or a tap outside it. [step] is
     * the dialog's own, so a dialog closing **after** its own button moved
     * the flow on (Continue, Delete) changes nothing; any other close ends
     * the flow with nothing deleted.
     */
    fun onDeleteDialogDismissed(step: DeleteStep) {
        if (_uiState.value.deleteStep != step) return
        _uiState.update { it.copy(deleteStep = DeleteStep.NONE) }
    }

    /**
     * Deletes the Circle: owner only, after both confirmations. Every member
     * loses the band at once (their `deviceViewers` grants go in the same
     * write). The screen closes; Track falls back to the owner's own band.
     */
    private fun deleteCircle() {
        if (!_uiState.value.isOwner) {
            _events.trySend(CircleManagementEvent.ShowMessage(MSG_NOT_AUTHORIZED))
            return
        }
        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            circleRepository.deleteCircle(circleId).fold(
                onSuccess = {
                    leftOrClosed = true
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(MSG_CIRCLE_DELETED))
                    _events.send(CircleManagementEvent.Close)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isMutating = false) }
                    _events.send(CircleManagementEvent.ShowMessage(messageFor(err)))
                }
            )
        }
    }

    private fun startObserving() {
        circlesJob?.cancel()
        membersJob?.cancel()
        deviceJobs.values.forEach { it.cancel() }
        deviceJobs.clear()

        circlesJob = viewModelScope.launch {
            circleRepository.observeMyCircles().collect { result ->
                result.onSuccess { circles ->
                    val found = circles.firstOrNull { it.id == circleId }
                    if (found != null) {
                        val myUid = authRepository.currentUser()?.id
                        _uiState.update {
                            it.copy(circle = found, isOwner = myUid != null && found.ownerUid == myUid)
                        }
                    }
                }
            }
        }

        membersJob = viewModelScope.launch {
            circleRepository.observeCircleMembers(circleId).collect { result ->
                result.onFailure { err ->
                    if (!leftOrClosed && (err is CircleError.NotMember || err is CircleError.PermissionDenied)) {
                        leftOrClosed = true
                        _events.send(CircleManagementEvent.ShowMessage(MSG_NO_LONGER_MEMBER))
                        _events.send(CircleManagementEvent.Close)
                        return@collect
                    }
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = messageFor(err))
                    }
                }.onSuccess { members ->
                    rawMembers = members
                    syncDeviceListeners(members.mapNotNull { it.deviceId }.toSet())
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                    rebuildMembers()
                }
            }
        }
    }

    private fun syncDeviceListeners(wantedDeviceIds: Set<String>) {
        val iter = deviceJobs.iterator()
        while (iter.hasNext()) {
            val (deviceId, job) = iter.next()
            if (deviceId !in wantedDeviceIds) {
                job.cancel()
                iter.remove()
                bandReports.remove(deviceId)
                latestAlerts.remove(deviceId)
            }
        }
        val factory = alertRepositoryForBand ?: return
        for (deviceId in wantedDeviceIds) {
            if (deviceId in deviceJobs) continue
            deviceJobs[deviceId] = viewModelScope.launch {
                factory(deviceId).observeLatestAlert().collect { result ->
                    result.onSuccess { alert ->
                        val prev = bandReports[deviceId] ?: BandReport.NONE
                        bandReports[deviceId] = prev.after(alert)
                        latestAlerts[deviceId] = alert
                        rebuildMembers()
                    }
                }
            }
        }
    }

    private fun rebuildMembers() {
        val now = clock.nowMillis()
        val currentUser = authRepository.currentUser()
        val providers = authRepository.currentUserProviders()

        val uiList = rawMembers.map { member ->
            val face = if (member.isCurrentUser && member.photoUrl.isNullOrBlank() && currentUser != null) {
                BandMarkerFace.of(
                    currentUser.copy(name = member.displayName.ifBlank { currentUser.name }),
                    providers
                )
            } else {
                BandMarkerFace.ofMember(member.displayName, null, member.photoUrl)
            }

            val report = member.deviceId?.let { bandReports[it] } ?: BandReport.NONE
            CircleMemberUi(
                uid = member.uid,
                displayName = member.displayName,
                photoUrl = face.photoUrl,
                role = member.role,
                deviceId = member.deviceId,
                isCurrentUser = member.isCurrentUser,
                face = face,
                hasReported = report.hasReported,
                location = report.location,
                battery = report.battery,
                isOnline = report.isReporting(now),
                elapsed = report.elapsed(now),
                locationFromTracking = report.locationFromTracking,
                latestAlert = member.deviceId?.let { latestAlerts[it] }
            )
        }
        _uiState.update { it.copy(members = uiList) }
    }

    private fun messageFor(error: Throwable): String = when (error) {
        CircleError.NotSignedIn -> MSG_NOT_SIGNED_IN
        CircleError.InvalidName -> MSG_INVALID_NAME
        CircleError.NotMember -> MSG_NO_LONGER_MEMBER
        CircleError.OwnerCannotLeave -> MSG_OWNER_CANNOT_LEAVE
        CircleError.NotAuthorized,
        CircleError.PermissionDenied -> MSG_NOT_AUTHORIZED
        CircleError.ClockUnavailable -> MSG_CHECK_CLOCK
        else -> MSG_NETWORK
    }

    companion object {
        const val TICK_INTERVAL_MS = 30_000L

        const val MSG_NOT_SIGNED_IN = "Please sign in again."
        const val MSG_INVALID_NAME = "Enter a Circle name (1–60 characters)."
        const val MSG_NOT_AUTHORIZED = "Only the Circle's owner can do that."
        const val MSG_OWNER_CANNOT_LEAVE = "You own this Circle. Delete it instead of leaving."
        const val MSG_NO_LONGER_MEMBER = "You are no longer a member of this Circle."
        const val MSG_NETWORK = "Couldn't reach Circle service. Check your connection."
        const val MSG_CHECK_CLOCK = "Couldn't make a new code. Check your phone's date and time, then try again."
        const val MSG_RENAMED = "Circle renamed."
        const val MSG_CODE_REGENERATED = "New invitation code generated."
        const val MSG_MEMBER_REMOVED = "Member removed from Circle."
        const val MSG_LEFT_CIRCLE = "You left the Circle."
        const val MSG_CIRCLE_DELETED = "Circle deleted."

        private fun defaultStaleTicks(): Flow<Unit> = flow {
            while (true) {
                delay(TICK_INTERVAL_MS)
                emit(Unit)
            }
        }

        fun factory(circleId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CircleManagementViewModel(
                    circleId = circleId,
                    circleRepository = RepositoryProvider.circleRepository,
                    authRepository = RepositoryProvider.authRepository,
                    alertRepositoryForBand = RepositoryProvider::alertRepositoryFor
                )
            }
        }
    }
}
