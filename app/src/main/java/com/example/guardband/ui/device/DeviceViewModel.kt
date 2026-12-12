package com.example.guardband.ui.device

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.BandRepository
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.data.repository.BandSelectionStore
import com.example.guardband.data.repository.DisplayNameError
import com.example.guardband.data.repository.DisplayNameRepository
import com.example.guardband.data.repository.DisplayNameWritePlan
import com.example.guardband.data.repository.PhoneError
import com.example.guardband.data.repository.PhoneRepository
import com.example.guardband.data.repository.PhoneWritePlan
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.ui.account.EmailVerification
import com.example.guardband.ui.alert.AlertUiState
import com.example.guardband.ui.contacts.ContactsUiState
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.BandReport
import com.example.guardband.ui.track.BandStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Device tab: the band, the account connected to it, and a placeholder for
 * pairing. The Profile tab until 2026-10-27; its header (avatar, name,
 * email) is the top of this screen.
 *
 * **No listener of its own.** Everything live is handed over by the Fragment
 * from the two host-scoped ViewModels that already read it, as Track's pins
 * are:
 *  - [onAlertsChanged]: the history window behind Track's sheet and Alert
 *    history ([AlertUiState]). The band's newest report
 *    ([AlertUiState.newestReport], tracking updates included) feeds
 *    [BandReport], the same rules Track applies to `latest`; the last alert
 *    is [AlertUiState.latest] (D2) and its place name the one the alert
 *    screens already found. "Now" is [AlertUiState.nowMillis], which that
 *    ViewModel moves on every 30 s, so "Last seen" ages with no ticker here.
 *  - [onContactsChanged]: the Safety tab's state, for the account's own
 *    phone number (the contacts count row was replaced by the display name
 *    on 2026-12-12).
 *
 * The header and the connected-account card come from the session, read
 * synchronously; the `users/{uid}` record then replaces the name and email,
 * as the Profile tab did, and gives the display name. That one-shot read is
 * the only call this makes.
 *
 * **The tab is the account's own band.** [bandRepository] says which band
 * the account wears ([BandSelection.ownBandOf]): none is
 * [DevicePairing.Unpaired], even when it watches friends' bands, which
 * belong to Track. The id is for display only; which band the alert screens
 * read is the repository's wiring, never this ViewModel's.
 *
 * **Only the own band's alerts count (2026-12-06).** The alert screens follow
 * Track's switcher ([BandSelectionStore]), so while Track shows a guarded
 * Circle's band their state is that band's. It is ignored then, and the card
 * keeps what the own band last said, aging on the next state the tab does
 * accept. Without this the card would show another wearer's battery and last
 * seen under this account's band id.
 *
 * The Settings row navigates through
 * [HomeViewModel][com.example.guardband.ui.home.HomeViewModel]. The only
 * events are the editors of the display name row (2026-12-12) and the phone
 * row (2026-12-10), and their messages. A display name is saved through
 * [DisplayNameRepository], with every Circle copy, and the stored value comes
 * back as the save's result. The
 * number itself comes from the Safety tab's ViewModel ([onContactsChanged]),
 * so the row adds no listener; a save goes through [PhoneRepository], and
 * the new number arrives back the same way. Nothing here
 * logs: the state holds the band's position (as a place name), an email and
 * a photo link.
 */
class DeviceViewModel(
    private val authRepository: AuthRepository,
    private val userProfileRepository: UserProfileRepository,
    private val bandRepository: BandRepository,
    private val bandSelectionStore: BandSelectionStore? = null,
    private val phoneRepository: PhoneRepository? = null,
    private val displayNameRepository: DisplayNameRepository? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(sessionState())
    val uiState: StateFlow<DeviceUiState> = _uiState.asStateFlow()

    private val _events = Channel<DeviceEvent>(Channel.BUFFERED)
    val events: Flow<DeviceEvent> = _events.receiveAsFlow()

    /** What the band's reports add up to, by Track's rules. */
    private var band: BandReport = BandReport.NONE

    /** Whether the account's bands have been read at all. */
    private var bandsKnown = false

    /** The band the account wears, or null. */
    private var ownBandId: String? = null

    /** The alert screens' last state, so a band arriving later has a card at once. */
    private var lastAlerts: AlertUiState? = null

    /** Every band the account can open, so a stale switcher choice is told apart. */
    private var bandIds: Set<String> = emptySet()

    init {
        loadProfile()
        observeOwnBand()
    }

    /**
     * The alert screens' state changed: a read, a place name, or their 30 s
     * tick. A read still loading (the first, or a retry) changes nothing, so
     * a retry never blanks the card; a loaded window with no entries is the
     * band never having reported. With no band of its own the account's
     * alerts are a watched band's, and are ignored here.
     */
    fun onAlertsChanged(alerts: AlertUiState) {
        if (!alertsAreOwnBand()) return
        lastAlerts = alerts
        if (ownBandId != null && !alerts.isLoading) band = band.after(alerts.newestReport)
        renderPairing()
    }

    /**
     * Whether the alert screens are reading the own band: the switcher picked
     * nothing, picked it, or picked a band no longer offered (the screens
     * then fall back to the worn band, [BandSelection.watchedBandOf]). While
     * Track shows a guarded band the card keeps its last values: a known
     * limitation (docs/handoff.md), because the tab has no listener of its own.
     */
    private fun alertsAreOwnBand(): Boolean {
        val picked = bandSelectionStore?.selected?.value ?: return true
        return picked == ownBandId || picked !in bandIds
    }

    /**
     * A different band starts from nothing: its reports are not the old
     * one's. The alert screens follow the same band ([BandSelection] puts the
     * worn band first), so what they last said is folded in straight away.
     */
    private fun observeOwnBand() {
        viewModelScope.launch {
            bandRepository.observeBands()
                .onEach { list -> bandIds = list.mapTo(mutableSetOf()) { it.deviceId } }
                .map(BandSelection::ownBandOf)
                .distinctUntilChanged()
                .collect { bandId ->
                    bandsKnown = true
                    ownBandId = bandId
                    band = BandReport.NONE
                    val alerts = lastAlerts
                    if (bandId != null && alerts != null && !alerts.isLoading) {
                        band = band.after(alerts.newestReport)
                    }
                    renderPairing()
                }
        }
    }

    private fun renderPairing() {
        val bandId = ownBandId
        val pairing = when {
            !bandsKnown -> DevicePairing.Loading
            bandId == null -> DevicePairing.Unpaired
            else -> DevicePairing.Paired(bandId, lastAlerts?.let(::bandCard) ?: BandCard())
        }
        _uiState.update { it.copy(pairing = pairing) }
    }

    /** The Safety tab's state changed: only the account's own number is taken from it. */
    fun onContactsChanged(contacts: ContactsUiState) {
        _uiState.update { it.copy(ownPhone = contacts.ownPhone) }
    }

    // ── Display name (2026-12-12) ────────────────────────────────────────────

    fun onDisplayNameRowClicked() {
        val state = _uiState.value
        if (state.isSavingDisplayName) return
        _events.trySend(DeviceEvent.ShowDisplayNameEditor(state.shownDisplayName))
    }

    /**
     * The editor's Save. A blank field, or the first name itself, goes back
     * to the first name (nothing is stored for it, so it follows the name);
     * the same name again writes nothing, and a name too long or holding a
     * control character writes nothing either.
     */
    fun onDisplayNameSubmitted(text: String) {
        val state = _uiState.value
        when (val input = DisplayNameWritePlan.inputOf(text)) {
            DisplayNameWritePlan.Input.TooLong -> _events.trySend(DeviceEvent.ShowMessage(MSG_DISPLAY_NAME_TOO_LONG))
            DisplayNameWritePlan.Input.Invalid -> _events.trySend(DeviceEvent.ShowMessage(MSG_DISPLAY_NAME_INVALID))
            DisplayNameWritePlan.Input.Reset -> if (state.displayName != null) saveDisplayName(null)
            is DisplayNameWritePlan.Input.Store -> when (input.name) {
                state.displayName -> Unit
                state.firstName -> if (state.displayName != null) saveDisplayName(null)
                else -> saveDisplayName(input.name)
            }
        }
    }

    private fun saveDisplayName(name: String?) {
        val repository = displayNameRepository ?: return
        if (_uiState.value.isSavingDisplayName) return
        _uiState.update { it.copy(isSavingDisplayName = true) }
        viewModelScope.launch {
            val result = repository.saveDisplayName(name)
            _uiState.update { state ->
                state.copy(
                    isSavingDisplayName = false,
                    displayName = result.getOrElse { state.displayName }
                )
            }
            val message = result.fold(
                onSuccess = { if (it == null) MSG_DISPLAY_NAME_RESET else MSG_DISPLAY_NAME_SAVED },
                onFailure = { error ->
                    when (error) {
                        DisplayNameError.TooLong -> MSG_DISPLAY_NAME_TOO_LONG
                        DisplayNameError.Invalid -> MSG_DISPLAY_NAME_INVALID
                        DisplayNameError.Unconfirmed -> MSG_DISPLAY_NAME_UNCONFIRMED
                        DisplayNameError.PermissionDenied -> MSG_DISPLAY_NAME_REFUSED
                        else -> MSG_NO_CONNECTION
                    }
                }
            )
            _events.send(DeviceEvent.ShowMessage(message))
        }
    }

    // ── Your phone number (2026-12-10) ───────────────────────────────────────

    fun onPhoneRowClicked() {
        val state = _uiState.value
        if (state.isSavingPhone) return
        _events.trySend(DeviceEvent.ShowPhoneEditor(state.ownPhone))
    }

    /**
     * The editor's Save. A blank field removes the number; a number that is
     * not a Philippine mobile, or the same one, writes nothing.
     */
    fun onPhoneSubmitted(text: String) {
        val stored = _uiState.value.ownPhone
        when (val input = PhoneWritePlan.inputOf(text)) {
            PhoneWritePlan.Input.Invalid -> _events.trySend(DeviceEvent.ShowMessage(MSG_PHONE_INVALID))
            PhoneWritePlan.Input.Remove -> if (stored != null) save(null)
            is PhoneWritePlan.Input.Store -> if (input.phone != stored) save(input.phone)
        }
    }

    /** The editor's Remove: the number and every Circle copy go. */
    fun onPhoneRemoveClicked() {
        if (_uiState.value.ownPhone != null) save(null)
    }

    private fun save(phone: String?) {
        val repository = phoneRepository ?: return
        if (_uiState.value.isSavingPhone) return
        _uiState.update { it.copy(isSavingPhone = true) }
        viewModelScope.launch {
            val result = repository.savePhone(phone)
            _uiState.update { it.copy(isSavingPhone = false) }
            val message = result.fold(
                onSuccess = { if (it == null) MSG_PHONE_REMOVED else MSG_PHONE_SAVED },
                onFailure = { error ->
                    when (error) {
                        PhoneError.Invalid -> MSG_PHONE_INVALID
                        PhoneError.Unconfirmed -> MSG_PHONE_UNCONFIRMED
                        PhoneError.PermissionDenied -> MSG_PHONE_REFUSED
                        else -> MSG_NO_CONNECTION
                    }
                }
            )
            _events.send(DeviceEvent.ShowMessage(message))
        }
    }

    private fun bandCard(alerts: AlertUiState): BandCard {
        val now = alerts.nowMillis
        val latest = alerts.latest
        return BandCard(
            isLoading = alerts.isLoading && !band.hasReported,
            errorMessage = if (alerts.errorMessage != null && !band.hasReported) MSG_BAND_UNAVAILABLE else null,
            hasReported = band.hasReported,
            isReporting = band.isReporting(now),
            lastSeen = band.elapsed(now),
            battery = band.battery,
            isBatteryLow = band.isBatteryLow,
            lastAlert = latest?.let { alert ->
                LastAlert(
                    alert = alert,
                    elapsed = BandStatus.parseIsoUtcMillis(alert.timestamp)
                        ?.let { BandStatus.elapsedSince(it, now) },
                    placeName = alerts.placeNameFor(alert)
                )
            },
            position = positionOf(alerts)
        )
    }

    /**
     * Only an alert's position is named, and only by the name the alert
     * screens already found for it: a tracking update's position is never
     * sent to the geocoder, so it reads as [BandPosition.Moving].
     */
    private fun positionOf(alerts: AlertUiState): BandPosition =
        BandPosition.of(band.location, band.locationFromTracking, alerts.placeNames)

    private fun loadProfile() {
        val uid = authRepository.currentUser()?.id ?: return
        viewModelScope.launch {
            // A missing record or a failed read keeps the session's values:
            // the user's own name and address are still worth showing.
            userProfileRepository.fetchProfile(uid).onSuccess { profile ->
                _uiState.update { state ->
                    state.copy(
                        header = state.header.copy(
                            name = profile?.name?.takeUnless { it.isBlank() } ?: state.header.name,
                            email = profile?.email?.takeUnless { it.isBlank() } ?: state.header.email
                        ),
                        // A save made before the read answered wins.
                        displayName = if (state.isSavingDisplayName) state.displayName else profile?.displayName
                    )
                }
            }
        }
    }

    /** What the session alone can fill, before anything is read. */
    private fun sessionState(): DeviceUiState {
        val user = authRepository.currentUser()
        val providers = authRepository.currentUserProviders()
        return DeviceUiState(
            header = DeviceHeader(
                name = user?.name?.takeUnless { it.isBlank() } ?: DEFAULT_USER_NAME,
                email = user?.email.orEmpty(),
                face = BandMarkerFace.of(user, providers)
            ),
            pairing = DevicePairing.Loading,
            account = ConnectedAccount(
                signInMethod = signInMethodOf(providers),
                emailVerified = EmailVerification.of(providers, authRepository.isEmailVerified()).verified
            )
        )
    }

    private fun signInMethodOf(providers: Set<SignInProvider>): SignInMethod {
        val password = SignInProvider.PASSWORD in providers
        val google = SignInProvider.GOOGLE in providers
        return when {
            password && google -> SignInMethod.EMAIL_AND_GOOGLE
            password -> SignInMethod.EMAIL
            google -> SignInMethod.GOOGLE
            else -> SignInMethod.UNKNOWN
        }
    }

    companion object {
        const val DEFAULT_USER_NAME = "User"

        const val MSG_BAND_UNAVAILABLE = "Couldn't load your band's status."

        // DESIGN: Jul (wording)
        const val MSG_PHONE_SAVED = "Your number is saved."
        const val MSG_PHONE_REMOVED = "Your number is removed."
        const val MSG_PHONE_INVALID = "Enter a Philippine mobile number, like 09171234567."
        const val MSG_PHONE_UNCONFIRMED = "Could not confirm the change. It may still save when you reconnect."
        const val MSG_PHONE_REFUSED = "Your number couldn't be saved."
        const val MSG_NO_CONNECTION = "No connection. Check your network and try again."

        // DESIGN: Jul (wording)
        const val MSG_DISPLAY_NAME_SAVED = "Your display name is saved."
        const val MSG_DISPLAY_NAME_RESET = "Your first name shows again."
        const val MSG_DISPLAY_NAME_TOO_LONG = "Use 20 characters or fewer."
        const val MSG_DISPLAY_NAME_INVALID = "Keep your display name to one line."
        const val MSG_DISPLAY_NAME_UNCONFIRMED = "Could not confirm the change. It may still save when you reconnect."
        const val MSG_DISPLAY_NAME_REFUSED = "Your display name couldn't be saved."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DeviceViewModel(
                    RepositoryProvider.authRepository,
                    RepositoryProvider.userProfileRepository,
                    RepositoryProvider.bandRepository,
                    RepositoryProvider.bandSelectionStore,
                    RepositoryProvider.phoneRepository,
                    RepositoryProvider.displayNameRepository
                )
            }
        }
    }
}
