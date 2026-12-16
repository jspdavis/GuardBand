package com.example.guardband.ui.onboarding

import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.BandIdInput
import com.example.guardband.data.repository.BandRepository
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.data.repository.CircleError
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.ContactRepository
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.OwnCircle
import com.example.guardband.data.repository.PendingInviteStore
import com.example.guardband.data.repository.PhoneError
import com.example.guardband.data.repository.PhoneRepository
import com.example.guardband.data.repository.PhoneWritePlan
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.ui.contacts.ContactInput
import com.example.guardband.ui.contacts.ContactsViewModel
import com.example.guardband.ui.invite.InviteShareText
import com.example.guardband.ui.notifications.AlertNotificationPrefs
import com.example.guardband.ui.notifications.AlertOffer
import com.example.guardband.ui.notifications.AlertOfferEffect
import com.example.guardband.ui.notifications.AlertOfferFlow
import com.example.guardband.ui.onboarding.OnboardingGate.Step
import com.example.guardband.ui.track.ContactPromptPrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Setting an account up after consent (2026-12-06): pick a role, give a
 * mobile number or skip it (2026-12-10, both roles), then a wearer pairs a band, whose claim makes the band's one Circle (2026-12-10),
 * is offered its invite to share (optional), then may add emergency contacts
 * (optional, skippable, up to 3); a guardian may join a Circle with a code,
 * or skip.
 *
 * **Where it starts is [OnboardingGate]'s answer**, read through
 * [OnboardingReader], so a screen left half-way resumes where the stored data
 * says. After the pair step it is linear (2026-12-07): the invite, then
 * contacts, neither a gate step, so closing the app there lands on Track;
 * the Home gate makes the Circle if the claim could not.
 *
 * **Pairing another band asks first** (2026-12-10, [replaces]): the
 * old band's Circle ends with the claim, so its guardians must be invited
 * again.
 *
 * The role is a starting point, not a permission: guardians have no Circle
 * of their own because they have no band, which the rules check, not
 * because of the role. Back from the pair step and the join step returns to
 * the phone step when the role was chosen on this screen, otherwise to the
 * role choice; Back from the phone step returns to the role choice
 * ([onBack]), in the gate mode only.
 *
 * **The phone step is linear, never a gate step** (2026-12-10): it follows
 * the role choice and stores nothing about itself, so an account that
 * closes the app there resumes at pairing (a wearer) or on Track (a
 * guardian), and edits its number on the Device tab. It starts on the
 * stored number, else the Firebase account's ([PhoneRepository.suggestedPhone]).
 * The number is unverified; the screen does not say so (the docs do).
 *
 * **Alert notifications are offered twice** (2026-12-11, [AlertOffer]):
 * after a join (every mode) and after a pairing in the gate mode, unless
 * the alert watch is already on and allowed. Without it a guardian hears of
 * nothing, and a primary guardian's phone never rings for a panic. The rules
 * are [AlertOfferFlow]'s, shared with the Home host's promotion offer; the
 * answer only sets the switch ([AlertNotificationPrefs.watchEnabled]) and
 * starts the watch, and the step that follows waits for it.
 *
 * Nothing here logs a band id or an invite code.
 */
class OnboardingViewModel(
    private val mode: OnboardingMode,
    private val authRepository: AuthRepository,
    private val userProfileRepository: UserProfileRepository,
    private val bandRepository: BandRepository,
    private val circleRepository: CircleRepository,
    private val pendingInvites: PendingInviteStore,
    private val mockBand: MockBandSource?,
    private val contactRepository: ContactRepository,
    private val contactPrompt: ContactPromptPrefs,
    private val phoneRepository: PhoneRepository,
    private val alertPrefs: AlertNotificationPrefs,
    /** Whether the phone lets the app post notifications right now (`NotificationManagerCompat`). */
    private val notificationsAllowed: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private val reader = OnboardingReader(userProfileRepository)

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            isMockBandAvailable = mockBand != null,
            joinCode = pendingInvites.peek(clock())?.let(InviteCode::display).orEmpty()
        )
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _events = Channel<OnboardingEvent>(Channel.BUFFERED)
    val events: Flow<OnboardingEvent> = _events.receiveAsFlow()

    /** The band this screen paired, once it has. */
    private var pairedBandId: String? = null

    /** The pairing waiting on [OnboardingUiState.confirmReplaceBand]. */
    private var pendingPair: PendingPair? = null

    /** The contacts step's listener, started once when the step first shows. */
    private var contactsJob: Job? = null

    /** The look-up behind [OnboardingUiState.alreadyMemberNotice]; one at a time. */
    private var memberCheckJob: Job? = null

    /**
     * The role chosen on this screen: where the phone step leads, and where
     * Back from the next step returns. Null when the gate resumed past it.
     */
    private var chosenRole: UserRole? = null

    /** The alert-notifications offer: [OnboardingUiState.alertOffer] and its answers. */
    private val alertOffer = AlertOfferFlow(
        prefs = alertPrefs,
        notificationsAllowed = notificationsAllowed,
        onOffer = { offer ->
            _uiState.update {
                if (offer == null) it.copy(alertOffer = null)
                else it.copy(alertOffer = offer, isBusy = false, errorMessage = null)
            }
        },
        effects = { effect ->
            _events.trySend(
                when (effect) {
                    AlertOfferEffect.REQUEST_PERMISSION -> OnboardingEvent.RequestNotificationPermission
                    AlertOfferEffect.START_WATCH -> OnboardingEvent.StartAlertWatch
                    AlertOfferEffect.OPEN_SETTINGS -> OnboardingEvent.OpenNotificationSettings
                }
            )
        }
    )

    init {
        when (mode) {
            OnboardingMode.GATE -> evaluate()
            OnboardingMode.PAIR -> show(OnboardingScreen.PAIR_BAND)
            OnboardingMode.JOIN -> show(OnboardingScreen.JOIN)
        }
    }

    // ── What comes next ──────────────────────────────────────────────────────

    /** Reads the account and shows the step [OnboardingGate] gives, or leaves when done. */
    private fun evaluate() {
        val uid = authRepository.currentUser()?.id ?: return finish()
        _uiState.update { it.copy(screen = OnboardingScreen.CHECKING, isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            val step = withTimeoutOrNull(READ_TIMEOUT_MS) {
                val consent = userProfileRepository.consentRecord(uid).getOrElse { return@withTimeoutOrNull null }
                reader.nextStep(uid, consent).getOrNull()
            }
            when (step) {
                null -> _uiState.update { it.copy(screen = OnboardingScreen.FAILED, isBusy = false) }
                // Consent is the Home gate's to ask for; Home sends them there.
                Step.CONSENT, Step.DONE -> finish()
                Step.ROLE -> show(OnboardingScreen.ROLE)
                Step.PAIR_BAND -> show(OnboardingScreen.PAIR_BAND)
            }
        }
    }

    fun onRetryClicked() {
        if (_uiState.value.screen == OnboardingScreen.FAILED) evaluate()
    }

    /**
     * System Back. Returns true when it was handled here, in the gate mode:
     * from the phone step to the role choice, and from the pair or join step
     * to the phone step (or to the role choice when the gate resumed there).
     * Otherwise the Activity leaves (the gate mode's task is cleared, so that
     * leaves the app).
     */
    fun onBack(): Boolean {
        val state = _uiState.value
        if (mode != OnboardingMode.GATE || state.isBusy) return state.isBusy
        return when (state.screen) {
            OnboardingScreen.PHONE -> {
                show(OnboardingScreen.ROLE)
                true
            }
            OnboardingScreen.PAIR_BAND, OnboardingScreen.JOIN -> {
                show(if (chosenRole != null) OnboardingScreen.PHONE else OnboardingScreen.ROLE)
                true
            }
            // Setup is finished: Back leaves as Continue does.
            OnboardingScreen.DONE -> {
                finish()
                true
            }
            else -> false
        }
    }

    // ── Role ─────────────────────────────────────────────────────────────────

    fun onRoleChosen(role: UserRole) {
        val uid = authRepository.currentUser()?.id ?: return finish()
        if (_uiState.value.isBusy) return
        busy()
        viewModelScope.launch {
            userProfileRepository.saveRole(uid, role)
                .onSuccess {
                    chosenRole = role
                    showPhone()
                }
                .onFailure { fail(MSG_NO_CONNECTION) }
        }
    }

    // ── Your phone number (2026-12-10) ───────────────────────────────────────

    /** The phone step, on the stored number, else the Firebase account's, else empty. */
    private suspend fun showPhone() {
        val stored = withTimeoutOrNull(READ_TIMEOUT_MS) {
            phoneRepository.observeOwnPhone().first().getOrNull()
        }
        val prefill = stored ?: phoneRepository.suggestedPhone()
        storedPhone = stored
        _uiState.update { it.copy(phoneText = prefill.orEmpty()) }
        show(OnboardingScreen.PHONE)
    }

    /** What was stored when the step opened: a blank field then means "remove it". */
    private var storedPhone: String? = null

    fun onPhoneChanged(text: String) {
        _uiState.update { it.copy(phoneText = text, errorMessage = null) }
    }

    /**
     * Continue: stores the field (with every Circle copy, the repository's
     * job), then pairing or joining. A blank field removes a stored number,
     * and writes nothing when there was none. A number that is not a
     * Philippine mobile stays here with the reason; nothing is written.
     */
    fun onPhoneContinueClicked() {
        val state = _uiState.value
        if (state.screen != OnboardingScreen.PHONE || state.isBusy) return
        val input = PhoneWritePlan.inputOf(state.phoneText)
        when {
            input == PhoneWritePlan.Input.Invalid -> return fail(MSG_PHONE_INVALID)
            input == PhoneWritePlan.Input.Remove && storedPhone == null -> return afterPhone()
            input is PhoneWritePlan.Input.Store && input.phone == storedPhone -> return afterPhone()
        }
        busy()
        viewModelScope.launch {
            phoneRepository.savePhone(state.phoneText)
                .onSuccess { phone ->
                    storedPhone = phone
                    afterPhone()
                }
                .onFailure { error -> fail(if (error == PhoneError.Invalid) MSG_PHONE_INVALID else MSG_NO_CONNECTION) }
        }
    }

    /** Skip for now: nothing is written; the Device tab has the number later. */
    fun onPhoneSkipClicked() {
        val state = _uiState.value
        if (state.screen != OnboardingScreen.PHONE || state.isBusy) return
        afterPhone()
    }

    private fun afterPhone() {
        show(if (chosenRole == UserRole.WEARER) OnboardingScreen.PAIR_BAND else OnboardingScreen.JOIN)
    }

    // ── Pair a band ──────────────────────────────────────────────────────────

    fun onBandIdChanged(text: String) {
        _uiState.update { it.copy(bandIdText = text, errorMessage = null) }
    }

    fun onPairClicked() {
        if (_uiState.value.isBusy) return
        val id = BandIdInput.deviceIdOf(_uiState.value.bandIdText)
            ?: return _uiState.update { it.copy(errorMessage = MSG_BAND_ID_INVALID) }
        pair(id)
    }

    /** "Scan the band's QR code": the Activity opens the scanner ([BandQrScanner]). */
    fun onScanBandClicked() {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(errorMessage = null) }
        _events.trySend(OnboardingEvent.LaunchBandScanner)
    }

    /**
     * What the scanner gave. A band's code fills the field and pairs at once,
     * through the same path as a typed id (so a worn band is still asked
     * about first); any other code is refused before a write. Cancelled is
     * silent: the wearer closed the scanner on purpose.
     */
    fun onBandScanned(result: BandQrScanResult) {
        if (_uiState.value.isBusy) return
        when (result) {
            BandQrScanResult.Cancelled -> Unit
            BandQrScanResult.NoCameraPermission ->
                _uiState.update { it.copy(errorMessage = MSG_SCAN_NO_CAMERA) }
            is BandQrScanResult.Scanned -> {
                val id = BandIdInput.fromScan(result.text)
                    ?: return _uiState.update { it.copy(errorMessage = MSG_SCAN_NOT_A_BAND) }
                _uiState.update { it.copy(bandIdText = id, errorMessage = null) }
                pair(id)
            }
        }
    }

    private fun pair(id: String) {
        busy()
        viewModelScope.launch {
            if (replaces(wornBand(), id)) askToReplace(PendingPair.Typed(id)) else claim(id)
        }
    }

    /** Debug builds only: pairs the Mock Sender's band on this phone ([pairMockBand]). */
    fun onUseMockBandClicked() {
        val source = mockBand ?: return
        if (_uiState.value.isBusy) return
        busy()
        viewModelScope.launch {
            val worn = wornBand()
            // The mock identity is read here only when there is a band to
            // compare it with; an id that cannot be read now may become a new
            // one, so it asks, as for any other band.
            val asks = worn?.deviceId != null || worn == null && mode == OnboardingMode.PAIR
            if (asks && replaces(worn, source.bandId().getOrNull())) {
                askToReplace(PendingPair.Mock)
            } else {
                pairMockBand(source)
            }
        }
    }

    /**
     * "Pair this band" in the replace dialog: the pairing it held goes ahead,
     * and the claim deletes the old band's Circle in the same write.
     */
    fun onReplaceBandConfirmed() {
        val pending = pendingPair ?: return
        pendingPair = null
        _uiState.update { it.copy(confirmReplaceBand = false, isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            when (pending) {
                is PendingPair.Typed -> claim(pending.deviceId)
                PendingPair.Mock -> mockBand?.let { pairMockBand(it) } ?: _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    /** Cancel, or the dialog dismissed: nothing is paired, nothing changes. */
    fun onReplaceBandDismissed() {
        if (!_uiState.value.confirmReplaceBand) return
        pendingPair = null
        _uiState.update { it.copy(confirmReplaceBand = false, isBusy = false) }
    }

    /** The band this account wears, as read now; null when it cannot be read in time. */
    private suspend fun wornBand(): WornBand? = withTimeoutOrNull(READ_TIMEOUT_MS) {
        WornBand(BandSelection.ownBandOf(bandRepository.observeBands().first()))
    }

    /**
     * Whether pairing [deviceId] would replace the band this account wears
     * (2026-12-10): one Circle per band, so the claim deletes the old band's
     * Circle and its guardians must be invited again. Asked first, every
     * time. A null [deviceId] (not known yet) differs from any worn band.
     * When the worn band could not be read ([worn] null), the Device tab's
     * pairing asks anyway; the gate's never does, as the gate has just read
     * that there is no band.
     */
    private fun replaces(worn: WornBand?, deviceId: String?): Boolean {
        if (worn == null) return mode == OnboardingMode.PAIR
        val current = worn.deviceId ?: return false
        return deviceId != current
    }

    private fun askToReplace(pending: PendingPair) {
        pendingPair = pending
        _uiState.update { it.copy(confirmReplaceBand = true, isBusy = false) }
    }

    /** A pairing held for the replace dialog. */
    private sealed interface PendingPair {
        data class Typed(val deviceId: String) : PendingPair
        object Mock : PendingPair
    }

    /** The worn band as read; [deviceId] null means none. */
    private class WornBand(val deviceId: String?)

    /**
     * Debug builds only: forgets this phone's mock band and makes a new one,
     * for after a Console cleanup. The new id lands in the field; pairing it
     * is still a tap. A failure is the same brief message as pairing's.
     */
    fun onResetMockBandClicked() {
        val source = mockBand ?: return
        if (_uiState.value.isBusy) return
        busy()
        viewModelScope.launch {
            source.newBandId()
                .onSuccess { id -> _uiState.update { it.copy(bandIdText = id, isBusy = false) } }
                .onFailure { mockBandFailed() }
        }
    }

    /** Debug builds only: the Mock Sender, through `MockSenderLink`. */
    fun onOpenMockSenderClicked() {
        if (mockBand == null || _uiState.value.isBusy) return
        _events.trySend(OnboardingEvent.OpenMockSender)
    }

    /**
     * Pairs the mock band, recovering **once, silently** from the two ways a
     * stored mock identity goes stale:
     * - Firebase no longer knows it ([MockBandError.IdentityGone], after a
     *   Console cleanup): a new identity, then the claim.
     * - Another account owns its id ([BandError.AlreadyClaimed], the database
     *   kept while this phone paired it to someone else): a new identity and
     *   one more claim. The owned id is never taken over.
     *
     * One new identity per tap at most, so it cannot loop. When the recovery
     * fails too, or the band cannot sign in at all (offline, Anonymous
     * sign-in off), a brief message fades on its own ([mockBandFailed]); the
     * reason is in Logcat and on the Mock Sender. Any other claim failure is
     * worded as it is for a typed id, since that is the pairing failing, not
     * the mock band.
     */
    private suspend fun pairMockBand(source: MockBandSource) {
        var replaced = false
        var id = source.bandId().getOrElse { error ->
            if (error != MockBandError.IdentityGone) return mockBandFailed()
            replaced = true
            source.newBandId().getOrElse { return mockBandFailed() }
        }
        _uiState.update { it.copy(bandIdText = id) }
        var claimed = bandRepository.claimBand(id)
        if (claimed.exceptionOrNull() == BandError.AlreadyClaimed) {
            if (replaced) return mockBandFailed()
            id = source.newBandId().getOrElse { return mockBandFailed() }
            _uiState.update { it.copy(bandIdText = id) }
            claimed = bandRepository.claimBand(id)
            if (claimed.isFailure) return mockBandFailed()
        }
        claimed
            .onSuccess {
                pairedBandId = id
                paired()
            }
            .onFailure { error -> fail(bandMessageFor(error)) }
    }

    /** The mock band could not be set up: a message that fades, never one that stays. */
    private fun mockBandFailed() {
        _uiState.update { it.copy(isBusy = false) }
        _events.trySend(OnboardingEvent.ShowBriefMessage(MSG_MOCK_BAND_FAILED))
    }

    private suspend fun claim(deviceId: String) {
        bandRepository.claimBand(deviceId)
            .onSuccess {
                pairedBandId = deviceId
                paired()
            }
            .onFailure { error -> fail(bandMessageFor(error)) }
    }

    /**
     * A band is paired, and the claim made its Circle in the same write
     * (2026-12-10). In the gate mode the invite step follows, optional and
     * **with no code yet**: a code is a live 24 h credential, so it is made
     * only on a tap ([onCreateInviteClicked]); Skip makes nothing. From the
     * Device tab ([OnboardingMode.PAIR]) the screen leaves for the tabs.
     */
    private fun paired() {
        if (mode == OnboardingMode.GATE) {
            offerAlertNotifications(AlertOffer.Wearer) { showInvite(code = null, error = null) }
        } else {
            _events.trySend(OnboardingEvent.ShowMessage(MSG_PAIRED))
            finish()
        }
    }

    // ── The band's Circle and its invite ─────────────────────────────────────

    /**
     * Makes sure the band's one Circle exists (the claim has normally made
     * it already; its id is the band's id) and makes its invite. Stays on the
     * invite panel either way: without a code it offers Try again, and Skip
     * still goes on.
     */
    private suspend fun prepareInvite() {
        val outcome = circleRepository.ensureOwnCircle().getOrNull()
        val circleId = if (outcome == null || outcome == OwnCircle.Outcome.NO_BAND) null else ownBandId()
        if (circleId == null) {
            showInvite(code = null, error = MSG_INVITE_FAILED)
        } else {
            makeInvite(circleId)
        }
    }

    /** The band this account wears: the one just paired, else the stored one. */
    private suspend fun ownBandId(): String? =
        pairedBandId ?: withTimeoutOrNull(READ_TIMEOUT_MS) {
            BandSelection.ownBandOf(bandRepository.observeBands().first())
        }

    /** "Create invite", and its Try again after a failure: the only way a code is made here. */
    fun onCreateInviteClicked() {
        if (_uiState.value.screen != OnboardingScreen.INVITE || _uiState.value.isBusy) return
        busy()
        viewModelScope.launch { prepareInvite() }
    }

    private suspend fun makeInvite(circleId: String) {
        circleRepository.regenerateInviteCode(circleId)
            .onSuccess { code -> showInvite(code, error = null) }
            .onFailure { error ->
                showInvite(code = null, error = if (error == CircleError.ClockUnavailable) MSG_CHECK_CLOCK else MSG_INVITE_FAILED)
            }
    }

    private fun showInvite(code: String?, error: String?) {
        _uiState.update {
            it.copy(screen = OnboardingScreen.INVITE, inviteCode = code, isBusy = false, errorMessage = error)
        }
    }

    fun onShareInviteClicked() {
        val code = _uiState.value.inviteCode ?: return
        _events.trySend(OnboardingEvent.ShareInvite(InviteShareText.forCode(code)))
    }

    /**
     * Done on the invite, or Skip for now with no code (which makes none):
     * in the gate mode, a wearer's setup ends with the optional emergency
     * contacts step.
     */
    fun onInviteDoneClicked() {
        if (_uiState.value.isBusy) return
        if (mode == OnboardingMode.GATE) showContacts() else finish()
    }

    // ── Emergency contacts (optional, wearer only) ──────────────────────────

    /**
     * The wearer's last step: the numbers the band texts. Linear from the
     * invite, and **never a gate**: nothing is stored to say it was reached or
     * finished, so closing the app here lands on Track, whose prompt covers
     * it. The list is the stored one ([ContactRepository.observeContacts]),
     * never edited locally, like the Safety tab's.
     */
    private fun showContacts() {
        show(OnboardingScreen.CONTACTS)
        if (contactsJob != null) return
        contactsJob = viewModelScope.launch {
            contactRepository.observeContacts().collect { result ->
                result
                    .onSuccess { contacts -> _uiState.update { it.copy(contacts = contacts) } }
                    .onFailure { error -> brief(ContactInput.messageFor(error)) }
            }
        }
    }

    /** "Type a number": the shared editor, empty. At 3, the reason instead. */
    fun onTypeContactClicked() {
        if (refuseContactAdd()) return
        _events.trySend(OnboardingEvent.ShowContactEditor(null))
    }

    /** "Pick from contacts": the system picker (no permission). At 3, the reason instead. */
    fun onPickContactClicked() {
        if (refuseContactAdd()) return
        _events.trySend(OnboardingEvent.LaunchContactPicker)
    }

    /**
     * The picker's answer, as on the Safety tab: only the name and the tapped
     * number, which prefill the editor (the number in its stored form when it
     * is a Philippine mobile).
     */
    fun onContactPicked(name: String?, phone: String?) {
        if (phone.isNullOrBlank()) {
            if (name != null) brief(ContactsViewModel.MSG_PICKED_NO_NUMBER)
            return
        }
        _events.trySend(
            OnboardingEvent.ShowContactEditor(
                EmergencyContact(name = name.orEmpty().trim(), phone = ContactInput.prefillPhone(phone))
            )
        )
    }

    fun onPickerUnavailable() = brief(ContactsViewModel.MSG_NO_PICKER)

    fun onPickFailed() = brief(ContactsViewModel.MSG_PICK_FAILED)

    private fun refuseContactAdd(): Boolean {
        val state = _uiState.value
        if (state.screen != OnboardingScreen.CONTACTS || state.isBusy) return true
        if (state.contactsAddBlock != null) {
            brief(ContactsViewModel.MSG_CONTACTS_FULL)
            return true
        }
        return false
    }

    /**
     * The shared editor's Save: checked and worded exactly as on the Safety
     * tab ([ContactInput]); the phone goes to the repository as typed, which
     * normalises it. The new contact arrives through the list's flow.
     */
    fun onContactSubmitted(name: String, phone: String) {
        if (_uiState.value.isBusy) return
        ContactInput.problemWith(name, phone, _uiState.value.contacts)?.let { return brief(it) }
        busy()
        viewModelScope.launch {
            contactRepository.addContact(EmergencyContact(name = name, phone = phone))
                .onSuccess { _uiState.update { it.copy(isBusy = false) } }
                .onFailure { error -> contactWriteFailed(error) }
        }
    }

    /** After the shared delete confirmation: removes one, a mistyped one say. */
    fun onRemoveContactConfirmed(contactId: String) {
        if (_uiState.value.isBusy) return
        busy()
        viewModelScope.launch {
            contactRepository.deleteContact(contactId)
                .onSuccess { _uiState.update { it.copy(isBusy = false) } }
                .onFailure { error -> contactWriteFailed(error) }
        }
    }

    /**
     * "Skip" (none) or "Continue" (one or more): both go on to "You're all set", then Track,
     * with no warning. Either counts as having seen Track's contact prompt,
     * so it is not shown straight after; the prompt's own rule then holds (a
     * dismissal lasts until the wearer has a contact, so deleting back down
     * to none shows it again).
     */
    fun onContactsDoneClicked() {
        if (_uiState.value.screen != OnboardingScreen.CONTACTS || _uiState.value.isBusy) return
        authRepository.currentUser()?.id?.let(contactPrompt::dismiss)
        finishSetup()
    }

    private fun contactWriteFailed(error: Throwable) {
        _uiState.update { it.copy(isBusy = false) }
        brief(ContactInput.messageFor(error, hasFlaggedContact = ContactInput.hasFlagged(_uiState.value.contacts)))
    }

    private fun brief(text: String) {
        _events.trySend(OnboardingEvent.ShowBriefMessage(text))
    }

    // ── Join ─────────────────────────────────────────────────────────────────

    fun onJoinCodeChanged(text: String) {
        _uiState.update { it.copy(joinCode = text, errorMessage = null) }
        checkMembership(text)
    }

    /**
     * **Before Join is offered (2026-12-07):** once the field holds a whole
     * code (typed, or a `/join` link's), the invite is looked up and, if this
     * account is already in its Circle (the owner included), Join goes and an
     * inline line says so ([OnboardingUiState.alreadyMemberNotice]). A
     * waiting link for that code is dropped. A failed or slow look-up says
     * nothing: Join stays, and the join itself still refuses a member (as do
     * the rules: database-rules.md §12).
     */
    private fun checkMembership(text: String) {
        memberCheckJob?.cancel()
        if (_uiState.value.alreadyMemberNotice != null) _uiState.update { it.copy(alreadyMemberNotice = null) }
        val code = InviteCode.normalize(text) ?: return
        memberCheckJob = viewModelScope.launch {
            val circle = withTimeoutOrNull(READ_TIMEOUT_MS) {
                circleRepository.circleAlreadyJoined(code).getOrNull()
            } ?: return@launch
            // Still the code in the field.
            if (InviteCode.normalize(_uiState.value.joinCode) != code) return@launch
            alreadyMember(code)
        }
    }

    /** [code] is for a Circle the account is in: no Join, a line saying so, no waiting link. */
    private fun alreadyMember(code: String) {
        if (pendingInvites.peek(clock()) == code) pendingInvites.clear()
        _uiState.update { it.copy(alreadyMemberNotice = MSG_ALREADY_MEMBER, isBusy = false, errorMessage = null) }
    }

    fun onJoinClicked() {
        if (_uiState.value.isBusy || _uiState.value.alreadyMemberNotice != null) return
        val code = InviteCode.normalize(_uiState.value.joinCode)
            ?: return _uiState.update { it.copy(errorMessage = MSG_CODE_FORMAT) }
        busy()
        viewModelScope.launch {
            circleRepository.joinCircleByCode(code)
                .onSuccess { circle ->
                    pendingInvites.clear()
                    val wearer = circle.ownerShownName
                    _events.trySend(OnboardingEvent.ShowMessage(String.format(MSG_JOINED, wearer.ifEmpty { MSG_JOINED_FALLBACK })))
                    offerAlertNotifications(AlertOffer.Guardian(wearer)) { finishSetup() }
                }
                .onFailure { error ->
                    if (error == CircleError.AlreadyMember) {
                        // The look-up had not answered yet: the same inline line.
                        pendingInvites.clear()
                        alreadyMember(code)
                    } else {
                        if (error == CircleError.CodeExpired || error == CircleError.CodeNotFound) {
                            pendingInvites.clear()
                        }
                        fail(circleMessageFor(error))
                    }
                }
        }
    }

    /** "Not now": a guardian may join later from Track. The waiting link is dropped. Ends the setup ([finishSetup]). */
    fun onSkipJoinClicked() {
        if (_uiState.value.isBusy) return
        pendingInvites.clear()
        finishSetup()
    }

    // ── You're all set (2026-12-11) ─────────────────────────────────────────

    /**
     * The end of a setup: in the gate mode, the "You're all set" screen
     * ([OnboardingScreen.DONE]); from a screen opened over the tabs, straight
     * back to them.
     */
    private fun finishSetup() {
        if (mode == OnboardingMode.GATE) show(OnboardingScreen.DONE) else finish()
    }

    /** "You're all set"'s Continue: leaves for Home, as every setup used to. */
    fun onAllSetContinueClicked() {
        if (_uiState.value.screen != OnboardingScreen.DONE) return
        finish()
    }

    // ── Alert notifications (2026-12-11) ─────────────────────────────────────

    /** Shows [offer] and holds [then] for its answer, or runs [then] at once when the watch is on and allowed. */
    private fun offerAlertNotifications(offer: AlertOffer, then: () -> Unit) = alertOffer.offer(offer, then)

    /**
     * The dialog's positive button ([AlertOfferFlow.accept]): Turn on, or
     * Open settings on [AlertOffer.Blocked] and on an offer drawn blocked
     * ([shownBlocked]).
     */
    fun onAlertOfferAccepted(canAskPermission: Boolean, shownBlocked: Boolean = false) =
        alertOffer.accept(canAskPermission, shownBlocked)

    /** The system prompt's answer ([AlertOfferFlow.onPermissionResult]). */
    fun onNotificationPermissionResult(granted: Boolean) = alertOffer.onPermissionResult(granted)

    /** [offer]'s dialog went without its positive button ([AlertOfferFlow.dismissed]). */
    fun onAlertOfferDismissed(offer: AlertOffer) = alertOffer.dismissed(offer)

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun show(screen: OnboardingScreen) {
        _uiState.update { it.copy(screen = screen, isBusy = false, errorMessage = null) }
        // A code already in the field (a waiting link's) is checked as a typed one is.
        if (screen == OnboardingScreen.JOIN) checkMembership(_uiState.value.joinCode)
    }

    private fun busy() {
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
    }

    private fun fail(message: String) {
        _uiState.update { it.copy(isBusy = false, errorMessage = message) }
    }

    private fun finish() {
        _uiState.update { it.copy(isBusy = false) }
        _events.trySend(OnboardingEvent.Finish)
    }

    private fun bandMessageFor(error: Throwable): String = when (error) {
        BandError.AlreadyClaimed -> MSG_BAND_TAKEN
        BandError.NotAvailable -> MSG_BAND_NOT_AVAILABLE
        BandError.PermissionDenied -> MSG_BAND_REFUSED
        else -> MSG_NO_CONNECTION
    }

    private fun circleMessageFor(error: Throwable): String = when (error) {
        CircleError.NoBand -> MSG_NO_BAND
        CircleError.CodeNotFound -> MSG_CODE_NOT_FOUND
        CircleError.CodeExpired -> MSG_CODE_EXPIRED
        CircleError.CircleFull -> MSG_CIRCLE_FULL
        CircleError.PermissionDenied, CircleError.NotAuthorized -> MSG_REFUSED
        else -> MSG_NO_CONNECTION
    }

    companion object {
        /** Same as the Home gate's: an offline read waits forever without it. */
        const val READ_TIMEOUT_MS = 10_000L

        const val MSG_NO_CONNECTION = "No connection. Check your network and try again."
        const val MSG_BAND_ID_INVALID = "Enter the band id exactly as the band shows it."
        const val MSG_SCAN_NOT_A_BAND = "That isn't a GuardBand code. Scan the code on the band's screen."
        const val MSG_SCAN_NO_CAMERA = "Scanning needs the camera. Allow it, or type the band id instead."
        const val MSG_BAND_TAKEN = "That band is already paired to another account."
        const val MSG_BAND_NOT_AVAILABLE = "That band id can't be paired."
        const val MSG_BAND_REFUSED = "The band couldn't be paired. Check the id and try again."
        const val MSG_MOCK_BAND_FAILED = "Couldn't set up the mock band. Check your connection and try again."
        const val MSG_PAIRED = "Band paired."
        const val MSG_NO_BAND = "Pair your band before making a Circle."
        // DESIGN: Jul (wording)
        const val MSG_INVITE_FAILED = "Your invitation code couldn't be made. You can make one later on the Safety tab."
        const val MSG_CHECK_CLOCK =
            "Your Circle is ready, but its invitation code couldn't be made. Check your phone's date and time, then try again."
        const val MSG_CODE_FORMAT = "Enter the 8-character invitation code."
        const val MSG_CODE_NOT_FOUND = "That code doesn't match a Circle. Check it and try again."
        const val MSG_CODE_EXPIRED = "That code has expired. Ask for a new one."
        const val MSG_CIRCLE_FULL = "That Circle is full."
        const val MSG_REFUSED = "You can't do that in this Circle."
        // DESIGN: Jul (wording)
        const val MSG_JOINED = "You joined %s's Circle."
        const val MSG_JOINED_FALLBACK = "the wearer"
        const val MSG_ALREADY_MEMBER = "You're already in this Circle."
        const val MSG_PHONE_INVALID = ContactsViewModel.MSG_PHONE_INVALID

        const val EXTRA_MODE = "com.example.guardband.extra.ONBOARDING_MODE"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                OnboardingViewModel(
                    mode = modeOf(createSavedStateHandle()),
                    authRepository = RepositoryProvider.authRepository,
                    userProfileRepository = RepositoryProvider.userProfileRepository,
                    bandRepository = RepositoryProvider.bandRepository,
                    circleRepository = RepositoryProvider.circleRepository,
                    pendingInvites = RepositoryProvider.pendingInviteStore,
                    mockBand = MockBandSources.create(app),
                    contactRepository = RepositoryProvider.contactRepository,
                    contactPrompt = ContactPromptPrefs.from(app),
                    phoneRepository = RepositoryProvider.phoneRepository,
                    alertPrefs = AlertNotificationPrefs.from(app),
                    // The Application only, never an Activity: nothing to leak.
                    notificationsAllowed = { NotificationManagerCompat.from(app).areNotificationsEnabled() }
                )
            }
        }

        private fun modeOf(handle: SavedStateHandle): OnboardingMode =
            OnboardingMode.entries.find { it.name == handle.get<String>(EXTRA_MODE) } ?: OnboardingMode.GATE
    }
}
