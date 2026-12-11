package com.example.guardband.ui.onboarding

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.ui.contacts.AddBlock
import com.example.guardband.ui.contacts.ContactRow
import com.example.guardband.data.repository.InviteCode

/** Why the onboarding screen was opened; decides where it starts and where Done goes. */
enum class OnboardingMode {
    /** From the Home gate: start wherever [OnboardingGate] says, end on Home. */
    GATE,

    /**
     * From the Device tab's Pair a band: the pair step only, then back to the
     * tab. The claim makes the band's Circle (2026-12-10); no invite is offered.
     */
    PAIR,

    /** From a waiting `/join` link once the tabs are open: the join step, then back. */
    JOIN
}

/**
 * Which panel of the onboarding screen is showing. [CONTACTS] is the wearer's
 * optional last step, reached only from [INVITE] in [OnboardingMode.GATE]:
 * never an [OnboardingGate] step, so nothing stored can send anyone to it.
 * [PHONE] (2026-12-10) is the same: reached only from [ROLE], never a gate step.
 * [DONE] (2026-12-11, "You're all set") ends the gate mode's setup, after
 * the contacts step or the join step; it stores nothing, and Continue (or
 * Back) leaves as Finish always did.
 */
enum class OnboardingScreen { CHECKING, FAILED, ROLE, PHONE, PAIR_BAND, INVITE, CONTACTS, JOIN, DONE }

/**
 * Whether the setup screens' round back arrow shows: only where Back steps
 * within the flow or closes a screen opened over the tabs, never where it
 * would leave the app from the gate's first step.
 */
object OnboardingBackArrow {
    fun shown(mode: OnboardingMode, screen: OnboardingScreen): Boolean = when (screen) {
        OnboardingScreen.CHECKING, OnboardingScreen.FAILED, OnboardingScreen.DONE -> false
        else -> mode != OnboardingMode.GATE ||
            screen == OnboardingScreen.PHONE ||
            screen == OnboardingScreen.PAIR_BAND ||
            screen == OnboardingScreen.JOIN
    }
}

data class OnboardingUiState(
    val screen: OnboardingScreen = OnboardingScreen.CHECKING,
    /** A write or read is in flight: every button is disabled. */
    val isBusy: Boolean = false,
    val bandIdText: String = "",
    /** The phone step's field: the stored or suggested number, then what is typed. */
    val phoneText: String = "",
    /**
     * The pairing would replace the band the account wears, which ends that
     * band's Circle (2026-12-10): a dialog asks first, and nothing is paired
     * until it is accepted.
     */
    val confirmReplaceBand: Boolean = false,
    /** The band's Circle's code, once made; null before, or when making it failed. */
    val inviteCode: String? = null,
    val joinCode: String = "",
    /**
     * The code in the join field is for a Circle this account is already in
     * (2026-12-07): Join is not offered and this line says so, inline. Null
     * otherwise, and while the look-up is out.
     */
    val alreadyMemberNotice: String? = null,
    /** The last failure's wording, shown on the current panel; cleared by the next action. */
    val errorMessage: String? = null,
    /**
     * Debug builds only: "Use this phone's mock band", "Reset mock band" and
     * the Mock Sender link are offered.
     */
    val isMockBandAvailable: Boolean = false,
    /** The contacts step's list, as stored; empty until the first read lands. */
    val contacts: List<EmergencyContact> = emptyList(),
    /**
     * The alert-notifications offer on screen (2026-12-11), a dialog; null
     * when none is. The step it follows has already landed; the next one
     * waits for the answer.
     */
    val alertOffer: AlertOffer? = null
) {
    /**
     * The contacts step's one button: "Skip for now" with none, "Continue"
     * with one or more. Both lead to Track; no minimum anywhere.
     */
    val contactsButtonSkips: Boolean get() = contacts.isEmpty()

    /** The contacts step's rows, each with its reason when the band does not text it. */
    val contactRows: List<ContactRow> get() = ContactRow.rowsOf(contacts)

    /** Null while the contacts step may add one (up to 3); otherwise why not. */
    val contactsAddBlock: AddBlock? get() = AddBlock.of(contacts)

    /** The code as people read it aloud: `ABCD-2345`. */
    val inviteCodeDisplay: String? get() = inviteCode?.let(InviteCode::display)
}

/**
 * Why the alert-notifications offer is asking (2026-12-11). Alerts, and a
 * primary guardian's panic alarm, reach a phone only while its alert watch
 * runs, which is opt-in (Settings → Alert notifications), and being made a
 * primary guardian does not turn it on. So setup asks at the two moments a
 * band becomes this account's to hear from.
 */
sealed interface AlertOffer {

    /** A guardian just joined the Circle of [wearerName] (a first name; "" when the record holds none). */
    data class Guardian(val wearerName: String) : AlertOffer

    /** A wearer just paired a band, in the gate mode's setup. */
    object Wearer : AlertOffer

    /** "Turn on" was chosen, but the phone blocks the app's notifications: its settings are the way. */
    object Blocked : AlertOffer
}

/** One-shot events from [OnboardingViewModel]. */
sealed interface OnboardingEvent {
    /** Set up (or this mode's job is done): leave, as [OnboardingMode] says. */
    object Finish : OnboardingEvent

    /** Open the share sheet with [text]: the link and the code. */
    data class ShareInvite(val text: String) : OnboardingEvent

    /** A Toast: it outlives the screen, so it suits a message sent just before [Finish]. */
    data class ShowMessage(val text: String) : OnboardingEvent

    /** A Snackbar that fades on its own; the screen stays. Never a code or a reason. */
    data class ShowBriefMessage(val text: String) : OnboardingEvent

    /** Debug builds only: open the Mock Sender harness. */
    object OpenMockSender : OnboardingEvent

    /**
     * Open the shared contact editor (`ContactDialogs.showEditor`) for a new
     * contact: blank, or prefilled from the picker ([contact] with no id).
     */
    data class ShowContactEditor(val contact: EmergencyContact?) : OnboardingEvent

    /** Open the system contact picker (`PhoneContactPicker`). */
    object LaunchContactPicker : OnboardingEvent

    /** Ask for `POST_NOTIFICATIONS` (API 33+); the answer goes to `onNotificationPermissionResult`. */
    object RequestNotificationPermission : OnboardingEvent

    /** The switch is on and the phone allows it: start the alert watch now (`AlertWatch.start`). */
    object StartAlertWatch : OnboardingEvent

    /** Open this app's page in the phone's notification settings. */
    object OpenNotificationSettings : OnboardingEvent
}
