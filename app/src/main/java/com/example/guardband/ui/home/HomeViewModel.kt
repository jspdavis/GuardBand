package com.example.guardband.ui.home

import androidx.lifecycle.ViewModel
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.ProfileState
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.AuthRepository
import com.example.guardband.data.repository.BandSelectionStore
import com.example.guardband.data.repository.CircleRepository
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.data.repository.PendingInviteStore
import com.example.guardband.data.repository.ShareTokenRepository
import com.example.guardband.data.repository.UserProfileRepository
import com.example.guardband.ui.account.EmailVerification
import com.example.guardband.ui.avatar.AvatarPhoto
import com.example.guardband.ui.consent.ConsentGate
import com.example.guardband.ui.contacts.SafetySection
import com.example.guardband.ui.notifications.AlertNotificationPrefs
import com.example.guardband.ui.notifications.AlertOffer
import com.example.guardband.ui.notifications.AlertOfferEffect
import com.example.guardband.ui.notifications.AlertOfferFlow
import com.example.guardband.ui.notifications.AlertPermission
import com.example.guardband.ui.notifications.AlertReminder
import com.example.guardband.ui.notifications.PanicAlarmSignals
import com.example.guardband.ui.notifications.PanicKey
import com.example.guardband.ui.notifications.PrimaryPromotions
import com.example.guardband.ui.notifications.PrimaryPromptStore
import kotlinx.coroutines.Job
import com.example.guardband.ui.incident.IncidentEntry
import com.example.guardband.ui.onboarding.OnboardingGate
import com.example.guardband.ui.onboarding.OnboardingReader
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.PanicAcknowledgement
import com.example.guardband.ui.track.PanicAnswer
import com.example.guardband.ui.track.TrackView
import com.example.guardband.ui.track.TrackViews
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Host-level logic for [HomeActivity]: the second auth gate, requests to
 * open the pushed screens (Settings, Notifications, Alert history). No
 * UiState beyond [gate] — which
 * fragment is on screen is navigation, owned by the Activity.
 *
 * Scoped to the Activity, so tab Fragments share this instance through
 * `activityViewModels { HomeViewModel.Factory }` and forward top-bar clicks here.
 *
 * Auth gate: a fresh ViewModel re-checks the session, because Android can
 * restore this Activity directly without going through Splash.
 *
 * Now that the session is [com.google.firebase.auth.FirebaseAuth]'s persisted
 * user, it survives process death, so this check rarely fires — it used to be
 * the only thing standing between a dead in-memory session and a signed-out
 * user sitting on the Home screen. It is kept because it still catches a
 * restore after the account was signed out or disabled elsewhere, and because
 * the pushed Settings and Notifications screens inherit it.
 *
 * **Second check: an unfinished deletion.** A user whose data was deleted but
 * whose sign-in survived has a deletion marker at `users/{uid}`
 * ([ProfileState.DELETION_PENDING]). Every way into the app lands here - a
 * restored session from Splash, a Google sign-in - so this is
 * the one place that catches it, and it sends them to finish the deletion
 * ([HomeEvent.ResumeDeletion]) rather than into tabs that would write a
 * contact under a deleted account. A pending deletion always wins over the
 * consent check below.
 *
 * **Third check: an unverified email.** A password account (one made before
 * sign-in became Google-only on 2026-12-05) whose address is not verified yet is sent to
 * [VerifyRequiredActivity][com.example.guardband.ui.verify.VerifyRequiredActivity]
 * ([HomeEvent.RequireEmailVerification]) and never reaches the tabs; Google
 * accounts are never gated ([EmailVerification.requiredBeforeUse]). It is
 * synchronous - the flag rides on the session - so it runs before the
 * deletion read, and an unverified account skips that read entirely: the gate
 * screen's "Delete this account" opens Account information, which resumes a
 * pending deletion on its own. The flag is only as fresh as the session's last
 * reload, so a link opened in a browser can still read as unverified here;
 * the gate screen reloads as soon as it shows and lets them straight through.
 * **This is a product gate, not a security boundary** - see
 * `docs/auth.md` §4.
 *
 * **Fourth check: a missing consent record (2026-10-14).** An account with no
 * `users/{uid}/consent` - one made in the Console, or a Google account whose
 * record went missing, both of which [ProfileProvisioning][com.example.guardband.data.repository.ProfileProvisioning]
 * gives only a name and an email - is sent to the consent screen
 * ([HomeEvent.RequireConsent]) and never reaches the tabs. Only a **missing**
 * record counts ([ConsentGate.needsConsent]); an account that agreed to an
 * older version is let in. Someone who has just finished sign-up passes
 * without special treatment, because sign-up's own write stored their consent
 * before they got here - no flag is passed in, so none can go stale.
 *
 * **Fifth check: onboarding (2026-12-06).** An account with consent but no
 * role, or a wearer with no band ([OnboardingGate]), is sent to
 * the onboarding screen ([HomeEvent.RequireOnboarding]). Read after consent,
 * under the same timeout and with the same rule: a failed read is a Retry,
 * never onboarding and never the tabs. **The band's Circle is not a check**
 * (2026-12-10): once the gate is open, a wearer whose band has none gets
 * one in the background ([CircleRepository.ensureOwnCircle]); a failure
 * leaves the tabs open and is tried again on the next open.
 *
 * **The record is read before the tabs show** ([gate]). Both reads - the
 * deletion marker, then consent - run while [HomeGateState.CHECKING] keeps
 * the tabs covered, so nobody sees the app and is then taken out of it. A read
 * that fails, or takes longer than [GATE_READ_TIMEOUT_MS], is
 * [HomeGateState.FAILED]: a retry, **never** the consent screen and never the
 * tabs. Until 2026-10-14 a failed deletion read let the user in; it does not
 * any more, because "could not tell" must not open the app to an account that
 * may have no consent. The timeout matters: with no disk persistence, an
 * RTDB read made offline does not fail, it waits for a connection forever.
 *
 * **A tapped notification waits for the gate too.** Its target (Alert history,
 * Track on a guarded band's panic, or Settings from the watch's own
 * notification) is held until the gate is
 * [HomeGateState.OPEN] and then opened; any other outcome drops it, so a
 * notification is never a way past Login, verification, consent or a pending
 * deletion. A failed read keeps it for the Retry.
 *
 * **A guarded band's panic takes the host to Track (2026-12-12).** From the
 * open gate on, the newest panic of every band the account guards is read
 * ([AlertRepository.observeLatestPanic]); [PanicAutoNav] decides which one is
 * new, and the Circle and band go into the selection stores Track follows
 * (no second selection state) with [HomeEvent.ShowPanicOnTrack]. Once per
 * panic ([PanicNavStore]), never for the account's own band, never for an
 * answered panic. While the host is hidden ([onHostStopped]: another screen
 * of the app over it, or the app in the background) the jump waits, and is
 * checked again when it is back ([onHostStarted]). It never stops an alarm:
 * being moved to Track is not answering the panic.
 */
class HomeViewModel(
    private val authRepository: AuthRepository,
    private val userProfileRepository: UserProfileRepository,
    private val circleRepository: CircleRepository,
    private val pendingInvites: PendingInviteStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val bandSelectionStore: BandSelectionStore? = null,
    private val circleSelectionStore: CircleSelectionStore? = null,
    private val panicSignals: PanicAlarmSignals = PanicAlarmSignals.shared,
    /** The alert-notifications switch; null turns the promotion offer and the reminder off (tests of other things). */
    private val alertPrefs: AlertNotificationPrefs? = null,
    /** Whether the phone lets the app post notifications right now. */
    private val notificationsAllowed: () -> Boolean = { true },
    /** Which promotions to primary guardian this phone has seen; null turns the offer off. */
    private val primaryPrompts: PrimaryPromptStore? = null,
    /** Reads one named band, for the panic watch; null turns panic auto-navigation off. */
    private val alertRepositoryFor: ((String) -> AlertRepository)? = null,
    /** The panics this phone has already jumped to; null keeps them in memory only. */
    private val panicNavStore: PanicNavStore? = null,
    /** The own band's share token (feature/web-share); null skips the ensure step. */
    private val shareTokens: ShareTokenRepository? = null
) : ViewModel() {

    private val onboarding = OnboardingReader(userProfileRepository)

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = _events.receiveAsFlow()

    private val _gate = MutableStateFlow(HomeGateState.CHECKING)

    /** Whether the tabs may show yet. See the class KDoc. */
    val gate: StateFlow<HomeGateState> = _gate.asStateFlow()

    /**
     * The Safety tab section a tap elsewhere asked for (2026-12-11): the
     * Device tab's contacts row and Track's contact prompt want Contacts,
     * Track's Manage wants Circles or Watching. Held until the Safety tab
     * shows it ([onSafetySectionShown]), because the tab may not exist yet.
     */
    private val _safetySection = MutableStateFlow<SafetySection?>(null)
    val safetySection: StateFlow<SafetySection?> = _safetySection.asStateFlow()

    private val _trackSwitcherOpen = MutableStateFlow(false)

    /**
     * Track's switcher is open (2026-12-12). Its dim lives inside the Track
     * Fragment, which cannot reach the bottom bar, so the host dims the bar
     * too while this is true. A tap on the host's dim closes the switcher
     * ([onTrackSwitcherClosed]); Track closes its sheet when this turns false.
     */
    val trackSwitcherOpen: StateFlow<Boolean> = _trackSwitcherOpen.asStateFlow()

    /** Track opened its switcher. */
    fun onTrackSwitcherOpened() {
        _trackSwitcherOpen.value = true
    }

    /** The switcher closed (Track's own dim, a row, Back), or the host's dim over the bar was tapped. */
    fun onTrackSwitcherClosed() {
        _trackSwitcherOpen.value = false
    }

    private val _alertOffer = MutableStateFlow<AlertOffer?>(null)

    /**
     * The alert-notifications offer on screen (Batch A, 2026-12-11): an
     * [AlertOffer.Primary] when the account was made a primary guardian
     * while alert notifications are off or blocked, then [AlertOffer.Blocked]
     * if Turn on meets a blocked phone. Drawn by `AlertOfferDialog`.
     */
    val alertOffer: StateFlow<AlertOffer?> = _alertOffer.asStateFlow()

    /** The offer's rules, shared with onboarding; null without [alertPrefs]. */
    private val offerFlow: AlertOfferFlow? = alertPrefs?.let { prefs ->
        AlertOfferFlow(
            prefs = prefs,
            notificationsAllowed = notificationsAllowed,
            onOffer = { _alertOffer.value = it },
            effects = { effect ->
                _events.trySend(
                    when (effect) {
                        AlertOfferEffect.REQUEST_PERMISSION -> HomeEvent.RequestNotificationPermission
                        AlertOfferEffect.START_WATCH -> HomeEvent.StartAlertWatch
                        AlertOfferEffect.OPEN_SETTINGS -> HomeEvent.OpenNotificationSettings
                    }
                )
            }
        )
    }

    private val _alertReminder = MutableStateFlow<AlertReminder?>(null)

    /**
     * Track's alert-notifications reminder (Batch B, 2026-12-11): set while
     * the account is a primary guardian and alert notifications are off or
     * blocked, from the open gate on. Re-checked on every Circles change,
     * every answer to the offer, and [onNotificationsChecked] (the host's
     * `onResume`), because the phone's settings change outside the app.
     */
    val alertReminder: StateFlow<AlertReminder?> = _alertReminder.asStateFlow()

    /** The Circles watch (promotions and the reminder), started once the gate first opens. */
    private var circlesJob: Job? = null

    /** The account the Circles watch runs for; null until the gate opens. */
    private var watchedUid: String? = null

    /** The account's Circles as last read, for the reminder. */
    private var myCircles: List<Circle> = emptyList()

    /** The phone's last reported answer ([onNotificationsChecked]); null until the first. */
    private var notificationPermission: AlertPermission? = null

    /** The bands the account guards, each with its Circle: what the panic watch reads. */
    private val guardedBands = MutableStateFlow<Map<String, String>>(emptyMap())

    /** The panic watch, started with the Circles watch. */
    private var panicJob: Job? = null

    /** Panics handled in this process, beside [panicNavStore]. */
    private val handledPanics = mutableSetOf<PanicKey>()

    /** Whether the host is on screen ([onHostStarted], [onHostStopped]). */
    private var hostVisible = false

    /** A jump decided while the host was hidden, made when it is back. */
    private var pendingJump: PanicJump? = null

    private data class PanicJump(val key: PanicKey, val circleId: String, val alert: Alert)

    /** A notification's target, held until the gate opens. */
    private var pendingTarget: HomeLaunchTarget? = null

    /** The band whose alert was tapped, held with [pendingTarget]. */
    private var pendingBand: String? = null

    /** The panic an alarm's tap opens, held with [pendingTarget]. */
    private var pendingSequence: Long? = null

    init {
        runGate()
    }

    /**
     * Retry on the failed cover. Re-runs every check from the session down,
     * so a session that ended in the meantime goes to Login rather than being
     * read for.
     */
    fun onRetryClicked() {
        if (_gate.value != HomeGateState.FAILED) return
        _gate.value = HomeGateState.CHECKING
        runGate()
    }

    private fun runGate() {
        val uid = authRepository.currentUser()?.id
        when {
            uid == null -> leave(HomeEvent.NavigateToLogin)
            mustVerifyEmail() -> leave(HomeEvent.RequireEmailVerification)
            else -> checkRecord(uid)
        }
    }

    private fun mustVerifyEmail(): Boolean =
        EmailVerification.of(
            providers = authRepository.currentUserProviders(),
            isEmailVerified = authRepository.isEmailVerified()
        ).requiredBeforeUse

    private fun checkRecord(uid: String) {
        viewModelScope.launch {
            when (withTimeoutOrNull(GATE_READ_TIMEOUT_MS) { readRecord(uid) }) {
                RecordOutcome.DELETION_PENDING -> leave(HomeEvent.ResumeDeletion)
                RecordOutcome.NEEDS_CONSENT -> leave(HomeEvent.RequireConsent)
                RecordOutcome.NEEDS_ONBOARDING -> leave(HomeEvent.RequireOnboarding)
                RecordOutcome.OPEN -> {
                    _gate.value = HomeGateState.OPEN
                    syncPhotoIfNeeded(uid)
                    ensureOwnCircle()
                    ensureShareToken()
                    refreshMemberships()
                    // A tapped panic first, so it is handled before the panic
                    // watch's first read can jump for it a second time.
                    pendingTarget?.let { openTarget(it, pendingBand, pendingSequence) }
                    pendingTarget = null
                    pendingBand = null
                    pendingSequence = null
                    watchCircles(uid)
                    offerPendingInvite()
                }
                // Null is the timeout: the same as a failed read.
                RecordOutcome.FAILED, null -> _gate.value = HomeGateState.FAILED
            }
        }
    }

    /**
     * The deletion marker first, because a pending deletion wins - and its
     * record has no consent anyway. Consent is only read for a live (or
     * absent) record. Nothing here writes.
     */
    private suspend fun readRecord(uid: String): RecordOutcome {
        val state = userProfileRepository.profileState(uid).getOrElse {
            return RecordOutcome.FAILED
        }
        if (state == ProfileState.DELETION_PENDING) return RecordOutcome.DELETION_PENDING

        val consent = userProfileRepository.consentRecord(uid).getOrElse {
            return RecordOutcome.FAILED
        }
        if (ConsentGate.needsConsent(consent)) return RecordOutcome.NEEDS_CONSENT

        return when (onboarding.nextStep(uid, consent).getOrElse { return RecordOutcome.FAILED }) {
            OnboardingGate.Step.DONE -> RecordOutcome.OPEN
            // Consent was checked just above, so this is never CONSENT.
            else -> RecordOutcome.NEEDS_ONBOARDING
        }
    }

    /**
     * Best effort, once per open gate (2026-12-10): a wearer whose band has
     * no Circle gets one. Pairing makes it in the claim's own write, so this
     * only fills in after a claim that could not (an older build, a failed
     * read) or a Circle deleted by hand. Idempotent, and safe against a claim
     * racing it ([com.example.guardband.data.repository.OwnCircle]); an
     * account with no band reads one path and writes nothing. **Never a gate
     * step:** the tabs are already open, and a failure changes nothing on
     * screen; the next open tries again.
     */
    private fun ensureOwnCircle() {
        viewModelScope.launch { circleRepository.ensureOwnCircle() }
    }

    /**
     * Best effort, once per open gate (feature/web-share, 2026-12-12): a
     * wearer's band with no share token gets one, so the band can publish
     * its live incident page (docs/web-share.md). This is the migration for
     * bands paired before the token existed, and the retry for a pairing
     * whose token write failed. Write-once in the rules; an account with no
     * band reads one path and writes nothing. **Never a gate step**, and a
     * failure (offline, a ruleset without shareToken) changes nothing on
     * screen; the next open tries again.
     */
    private fun ensureShareToken() {
        val repository = shareTokens ?: return
        viewModelScope.launch { repository.ensureShareToken() }
    }

    /**
     * Best effort, once per open gate: the account's name and photo in each
     * member record, and a guardian's read access healed after a band change.
     * A failure changes nothing on screen.
     */
    private fun refreshMemberships() {
        viewModelScope.launch { circleRepository.refreshMyMemberships() }
    }

    /**
     * **Promotions to primary guardian** (Batch A, 2026-12-11). The account's
     * Circles are already read live by every tab; this listens too (the SDK
     * shares the one listen), from the open gate on, so a promotion made
     * while the app was closed shows on the next open, and one made while it
     * is open shows at once. [PrimaryPromotions] says which are new and what
     * this phone has seen, which is stored at once whether or not anything is
     * shown: one ask per promotion. An offer is made only when alert
     * notifications are off or blocked ([AlertOfferFlow.offer]), never over
     * another offer, and names the first wearer of a batch. The same
     * listener keeps [alertReminder] current (Batch B). A failed read
     * changes nothing.
     */
    private fun watchCircles(uid: String) {
        if (circlesJob != null) return
        if (offerFlow == null && alertRepositoryFor == null) return
        watchedUid = uid
        watchPanics(uid)
        circlesJob = viewModelScope.launch {
            circleRepository.observeMyCircles().collect { result ->
                val circles = result.getOrNull() ?: return@collect
                myCircles = circles
                guardedBands.value = guardedBandsOf(circles, uid)
                val flow = offerFlow ?: return@collect
                primaryPrompts?.let { store ->
                    val seen = store.seen(uid)
                    val step = PrimaryPromotions.step(uid, circles, seen)
                    if (step.seen != seen) store.setSeen(uid, step.seen)
                    val first = step.promoted.firstOrNull()
                    if (first != null && flow.current == null) {
                        flow.offer(AlertOffer.Primary(first.ownerShownName))
                    }
                }
                refreshReminder()
            }
        }
    }

    /** Every band the account guards (Track's guarded views), to its Circle; never its own band. */
    private fun guardedBandsOf(circles: List<Circle>, uid: String): Map<String, String> =
        TrackViews.of(ownBand = null, circles = circles, myUid = uid)
            .filterIsInstance<TrackView.Guarding>()
            .mapNotNull { view -> view.circle.bandId?.let { band -> band to view.circle.id } }
            .distinctBy { it.first }
            .toMap()

    /**
     * **Panic auto-navigation** (2026-12-12): one newest-panic listener per
     * guarded band, restarted when the bands change (each restart is a first
     * read again, which [PanicAutoNav] and the handled panics make harmless).
     */
    private fun watchPanics(uid: String) {
        val repositoryFor = alertRepositoryFor ?: return
        if (panicJob != null) return
        panicJob = viewModelScope.launch {
            guardedBands.collectLatest { bands ->
                coroutineScope {
                    bands.forEach { (band, circleId) ->
                        launch { watchBandPanic(uid, repositoryFor(band), band, circleId) }
                    }
                }
            }
        }
    }

    private suspend fun watchBandPanic(uid: String, repository: AlertRepository, bandId: String, circleId: String) {
        var firstRead = true
        var baseline: Long? = null
        repository.observeLatestPanic().collect { result ->
            // A failed read says nothing new; the listener stays and recovers.
            if (result.isFailure) return@collect
            val newest = result.getOrNull()
            val decision = PanicAutoNav.decide(
                bandId = bandId,
                newest = newest,
                firstRead = firstRead,
                baseline = baseline,
                handled = newest != null && isPanicHandled(uid, PanicKey(bandId, newest.sequenceId)),
                nowMs = clock()
            )
            firstRead = false
            baseline = decision.baseline
            val key = decision.candidate ?: return@collect
            val answer = readPanicAnswer(repository, key.sequenceId)
            if (!PanicAutoNav.shouldJump(answer, decision.onOpen)) {
                // Answered: never a candidate again. Unknown: left alone.
                if (answer != null) markPanicHandled(uid, key)
                return@collect
            }
            // A tap on its notification during the read handled it already.
            if (isPanicHandled(uid, key) || newest == null) return@collect
            markPanicHandled(uid, key)
            val jump = PanicJump(key, circleId, newest)
            if (hostVisible) jumpTo(jump) else pendingJump = jump
        }
    }

    private fun isPanicHandled(uid: String, key: PanicKey): Boolean =
        key in handledPanics ||
            key in panicSignals.opened.value ||
            panicNavStore?.isHandled(uid, key) == true

    private fun markPanicHandled(uid: String, key: PanicKey) {
        handledPanics += key
        panicNavStore?.markHandled(uid, key)
    }

    /** The panic's answer, from one read of its records; null when it could not be read in time. */
    private suspend fun readPanicAnswer(repository: AlertRepository, sequenceId: Long): PanicAnswer? {
        val records = withTimeoutOrNull(PANIC_ANSWER_TIMEOUT_MS) {
            repository.observePanicRecords().first()
        }?.getOrNull() ?: return null
        return PanicAcknowledgement.answerOf(
            sequenceId,
            records.acks,
            records.statuses.mapValues { it.value.status }
        )
    }

    /**
     * Track, on the panic's Circle and band: the same stores the Safety
     * tab's View Map writes, so Track's one selection follows and its red
     * state with it. A band the account no longer guards is not jumped to.
     */
    private fun jumpTo(jump: PanicJump) {
        if (pendingJump == jump) pendingJump = null
        if (guardedBands.value[jump.key.bandId] == null) return
        circleSelectionStore?.select(jump.circleId)
        bandSelectionStore?.select(jump.key.bandId)
        _trackSwitcherOpen.value = false
        _events.trySend(HomeEvent.ShowPanicOnTrack(jump.key.bandId, jump.key.sequenceId))
    }

    /**
     * The host is on screen (`onStart`). A jump decided while it was hidden
     * is made now, if the panic is still unanswered, under
     * [PanicAutoNav.STALE_AFTER_MS] old and not opened on this phone since.
     */
    fun onHostStarted() {
        hostVisible = true
        val jump = pendingJump ?: return
        val repositoryFor = alertRepositoryFor ?: return
        viewModelScope.launch {
            val sent = BandStatus.parseIsoUtcMillis(jump.alert.timestamp)
            val stale = sent != null && clock() - sent > PanicAutoNav.STALE_AFTER_MS
            if (stale || jump.key in panicSignals.opened.value) {
                if (pendingJump == jump) pendingJump = null
                return@launch
            }
            val answer = readPanicAnswer(repositoryFor(jump.key.bandId), jump.key.sequenceId)
            if (answer == PanicAnswer.ACKNOWLEDGED || answer == PanicAnswer.RESOLVED) {
                if (pendingJump == jump) pendingJump = null
                return@launch
            }
            if (hostVisible && pendingJump == jump) jumpTo(jump)
        }
    }

    /** The host is hidden (`onStop`): another screen of the app over it, or the app in the background. */
    fun onHostStopped() {
        hostVisible = false
    }

    /** [alertReminder] from the last Circles, the switch and the phone's answer. */
    private fun refreshReminder() {
        val prefs = alertPrefs ?: return
        _alertReminder.value = AlertReminder.of(
            myUid = watchedUid,
            circles = myCircles,
            switchOn = prefs.watchEnabled,
            allowed = notificationsAllowed(),
            permission = notificationPermission
        )
    }

    /**
     * The host's `onResume`, and after the system prompt: what the phone
     * says now ([AlertPermission]). Notifications can be turned on or off in
     * the phone's settings while the app is away, so the reminder is checked
     * again every time it comes back.
     */
    fun onNotificationsChecked(permission: AlertPermission) {
        notificationPermission = permission
        refreshReminder()
    }

    /**
     * A tap on Track's reminder: the offer's Turn on with no dialog
     * ([AlertOfferFlow.fix]): the switch, then the watch, the system
     * prompt, or the phone's settings when it is blocked.
     */
    fun onAlertReminderClicked() {
        val flow = offerFlow ?: return
        if (_alertReminder.value == null) return
        val permission = when {
            notificationsAllowed() -> AlertPermission.ALLOWED
            notificationPermission == AlertPermission.BLOCKED -> AlertPermission.BLOCKED
            else -> AlertPermission.ASKABLE
        }
        flow.fix(permission)
        refreshReminder()
    }

    /** The offer's positive button ([AlertOfferFlow.accept]). */
    fun onAlertOfferAccepted(canAskPermission: Boolean, shownBlocked: Boolean = false) {
        offerFlow?.accept(canAskPermission, shownBlocked)
        refreshReminder()
    }

    /** The system prompt's answer ([AlertOfferFlow.onPermissionResult]). */
    fun onNotificationPermissionResult(granted: Boolean) {
        offerFlow?.onPermissionResult(granted)
        refreshReminder()
    }

    /** [offer]'s dialog went without its positive button ([AlertOfferFlow.dismissed]). */
    fun onAlertOfferDismissed(offer: AlertOffer) {
        offerFlow?.dismissed(offer)
        refreshReminder()
    }

    /**
     * A `/join` link tapped before the account was set up, or while it was
     * signed out: offered once the tabs are open. The join screen clears it
     * when it is used or declined.
     *
     * **Not for a Circle the account is already in (2026-12-07).** The invite
     * is looked up first; for a Circle it is in (as owner or guardian) the
     * link is dropped and Track opens on that Circle's band instead
     * ([HomeEvent.ShowCircleOnTrack]): the owner's own band, or the guarded
     * Circle. A failed or slow look-up falls back to the join screen, which
     * checks again.
     */
    private fun offerPendingInvite() {
        val code = pendingInvites.peek(clock()) ?: return
        viewModelScope.launch {
            val circle = withTimeoutOrNull(GATE_READ_TIMEOUT_MS) {
                circleRepository.circleAlreadyJoined(code).getOrNull()
            }
            if (circle == null) {
                _events.trySend(HomeEvent.ShowJoinCircle)
                return@launch
            }
            pendingInvites.clear()
            val myUid = authRepository.currentUser()?.id
            circleSelectionStore?.select(
                if (circle.ownerUid == myUid) CircleSelectionStore.PERSONAL_MODE_ID else circle.id
            )
            circle.bandId?.let { bandSelectionStore?.select(it) }
            _events.trySend(HomeEvent.ShowCircleOnTrack(MSG_ALREADY_MEMBER))
        }
    }

    private fun syncPhotoIfNeeded(uid: String) {
        val user = authRepository.currentUser() ?: return
        val photoUrl = AvatarPhoto.urlFor(user, authRepository.currentUserProviders()) ?: return
        viewModelScope.launch {
            userProfileRepository.updatePhotoUrl(uid, photoUrl)
        }
    }

    private enum class RecordOutcome { DELETION_PENDING, NEEDS_CONSENT, NEEDS_ONBOARDING, OPEN, FAILED }

    /** Leaving the tabs: a held notification target goes with them. */
    private fun leave(event: HomeEvent) {
        pendingTarget = null
        pendingBand = null
        pendingSequence = null
        _events.trySend(event)
    }

    /**
     * A notification was tapped. Opens [target] now if the gate is open,
     * otherwise once it opens; dropped if the gate sends the user elsewhere.
     *
     * [bandId] is the band whose alert it was (2026-12-06). Alert history
     * opens on it: the choice goes into [BandSelectionStore], which the alert
     * screens follow and Track turns into the view that shows that band
     * ([com.example.guardband.ui.track.TrackViewModel]). A band the account no
     * longer sees is not honoured there: Track keeps its own view and writes
     * it back, so nothing opens that the account could not open itself.
     */
    fun onLaunchTargetRequested(target: HomeLaunchTarget, bandId: String? = null, sequenceId: Long? = null) {
        if (_gate.value == HomeGateState.OPEN) {
            openTarget(target, bandId, sequenceId)
        } else {
            pendingTarget = target
            pendingBand = bandId
            pendingSequence = sequenceId
        }
    }

    /**
     * [HomeLaunchTarget.TRACK_PANIC] (a guarded band's panic notification,
     * the alarm included, 2026-12-12) shows Track on that band: the Circle
     * and band go into the selection stores, as a panic's jump does
     * ([jumpTo]). It counts as opening the panic, so a ringing alarm stops on
     * this phone (as the Incident view's tap did before), and as handled, so
     * the panic watch does not jump for it again. Without a band and a panic
     * it opens Alert history instead.
     */
    private fun openTarget(target: HomeLaunchTarget, bandId: String?, sequenceId: Long? = null) {
        val band = bandId?.takeIf { it.isNotBlank() }
        if (target != HomeLaunchTarget.ALERT_NOTIFICATIONS && band != null) {
            bandSelectionStore?.select(band)
        }
        if (target == HomeLaunchTarget.TRACK_PANIC && band != null && sequenceId != null) {
            val key = PanicKey(band, sequenceId)
            panicSignals.markOpened(key)
            authRepository.currentUser()?.id?.let { markPanicHandled(it, key) }
            if (pendingJump?.key == key) pendingJump = null
            // Known once the Circles are read; before that Track finds the
            // view by the band alone.
            guardedBands.value[band]?.let { circleSelectionStore?.select(it) }
            _trackSwitcherOpen.value = false
            _events.trySend(HomeEvent.ShowPanicOnTrack(band, sequenceId))
            return
        }
        _events.trySend(
            when (target) {
                HomeLaunchTarget.ALERT_HISTORY, HomeLaunchTarget.TRACK_PANIC -> HomeEvent.ShowAlertHistory
                HomeLaunchTarget.ALERT_NOTIFICATIONS -> HomeEvent.ShowAlertNotifications
            }
        )
    }

    fun onSettingsClicked() {
        _events.trySend(HomeEvent.ShowSettings)
    }

    /** The Device tab's emergency-contacts row: the Safety tab, on Contacts. */
    fun onContactsSummaryClicked() {
        onSafetySectionRequested(SafetySection.CONTACTS)
    }

    /** Switch to the Safety tab, on [section]. */
    fun onSafetySectionRequested(section: SafetySection) {
        _safetySection.value = section
        _events.trySend(HomeEvent.ShowContacts)
    }

    /**
     * View Map on a Watching card (Stitch safety_watching, 2026-12-12): Track
     * on the Circle [circleId] and its band [bandId], chosen the way a `/join`
     * link for a Circle already joined chooses it. Track refuses a band no
     * view has any more and keeps its own.
     */
    fun onViewCircleOnTrack(circleId: String, bandId: String) {
        circleSelectionStore?.select(circleId)
        bandSelectionStore?.select(bandId)
        _events.trySend(HomeEvent.ShowTrack)
    }

    /** The Safety tab has shown the section asked for. */
    fun onSafetySectionShown() {
        _safetySection.value = null
    }

    fun onNotificationsClicked() {
        _events.trySend(HomeEvent.ShowNotifications)
    }

    /** "See all" on Track's recent-alerts panel. */
    fun onSeeAllAlertsClicked() {
        _events.trySend(HomeEvent.ShowAlertHistory)
    }

    /**
     * **The one way to open an Incident view.** Every entry point ends here: a
     * panic row in Track's sheet or in Alert history, a panic pin on the
     * Track map, and "View incident" on the band's bubble. Anything that is
     * not a panic ([IncidentEntry.opensIncident]) is ignored, so no caller
     * can open an incident for a check-in by mistake.
     */
    fun onOpenIncident(alert: Alert) {
        if (!IncidentEntry.opensIncident(alert)) return
        // Opening it stops this phone's alarm for it (Batch C1). The payload's
        // deviceId is its band: the rules refuse any other since 2026-12-06.
        panicSignals.markOpened(PanicKey(alert.deviceId, alert.sequenceId))
        _events.trySend(HomeEvent.ShowIncident(alert.sequenceId))
    }

    companion object {
        /**
         * How long the gate waits for the record before offering Retry. Both
         * reads share it. Long enough for a slow mobile connection; short
         * enough that an offline launch is not a spinner forever.
         */
        const val GATE_READ_TIMEOUT_MS = 10_000L

        /** How long the panic watch waits for a panic's answer before deciding without it. */
        const val PANIC_ANSWER_TIMEOUT_MS = 3_000L

        /** A `/join` link for a Circle the account is already in. */
        const val MSG_ALREADY_MEMBER = "You're already in this Circle."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                HomeViewModel(
                    RepositoryProvider.authRepository,
                    RepositoryProvider.userProfileRepository,
                    RepositoryProvider.circleRepository,
                    RepositoryProvider.pendingInviteStore,
                    bandSelectionStore = RepositoryProvider.bandSelectionStore,
                    circleSelectionStore = RepositoryProvider.circleSelectionStore,
                    alertPrefs = AlertNotificationPrefs.from(app),
                    // The Application only, never an Activity: nothing to leak.
                    notificationsAllowed = { NotificationManagerCompat.from(app).areNotificationsEnabled() },
                    primaryPrompts = PrimaryPromptStore.from(app),
                    alertRepositoryFor = RepositoryProvider::alertRepositoryFor,
                    panicNavStore = PanicNavStore.from(app),
                    shareTokens = RepositoryProvider.shareTokenRepository
                )
            }
        }
    }
}
