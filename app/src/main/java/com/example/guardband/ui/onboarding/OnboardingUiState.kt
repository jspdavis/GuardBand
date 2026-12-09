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
     * tab. It never makes a Circle (2026-12-07).
     */
    PAIR,

    /** From a waiting `/join` link once the tabs are open: the join step, then back. */
    JOIN,

    /**
     * From Track's "New circle" or "Create a circle" (2026-12-07): the create
     * step, its invite, then back to the tabs. A wearer may own several
     * Circles for one band.
     */
    CREATE
}

/**
 * Which panel of the onboarding screen is showing. [CONTACTS] is the wearer's
 * optional last step, reached only from [INVITE] in [OnboardingMode.GATE]:
 * never an [OnboardingGate] step, so nothing stored can send anyone to it.
 */
enum class OnboardingScreen { CHECKING, FAILED, ROLE, PAIR_BAND, CREATE_CIRCLE, INVITE, CONTACTS, JOIN }

data class OnboardingUiState(
    val screen: OnboardingScreen = OnboardingScreen.CHECKING,
    /** A write or read is in flight: every button is disabled. */
    val isBusy: Boolean = false,
    val bandIdText: String = "",
    /** Empty to start, so no Circle is made by one tap on Create (2026-12-07). */
    val circleName: String = "",
    /** The new Circle's code, once made; null before, or when making it failed. */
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
    val contacts: List<EmergencyContact> = emptyList()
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
}
