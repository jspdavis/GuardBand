package com.example.guardband.ui.onboarding

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.ui.contacts.ContactAdapter
import com.example.guardband.ui.contacts.ContactDialogs
import com.example.guardband.ui.contacts.PhoneContactPicker
import com.example.guardband.ui.home.HomeActivity
import com.example.guardband.utils.MockSenderLink
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

/**
 * Onboarding: one screen, one panel at a time ([OnboardingScreen]), driven by
 * [OnboardingViewModel]. Opened three ways ([OnboardingMode]): by the Home gate
 * (task cleared; Done goes to Home, which checks again), from the Device tab's
 * Pair a band, and for a waiting `/join` link once the tabs are open (both
 * over the tabs; Done returns to them).
 *
 * View ids: tv_onboarding_title, tv_onboarding_subtitle, progress_onboarding,
 * ll_onboarding_failed, btn_onboarding_retry, ll_onboarding_role,
 * btn_onboarding_role_wearer, btn_onboarding_role_guardian,
 * ll_onboarding_phone, et_onboarding_phone, btn_onboarding_phone_continue,
 * btn_onboarding_phone_skip, ll_onboarding_pair, et_onboarding_band_id, btn_onboarding_pair,
 * btn_onboarding_mock_band, ll_onboarding_mock_tools,
 * btn_onboarding_reset_mock_band, btn_onboarding_open_mock_sender, ll_onboarding_invite, tv_onboarding_invite_code,
 * tv_onboarding_invite_help, btn_onboarding_share, btn_onboarding_invite_create,
 * btn_onboarding_invite_done, ll_onboarding_contacts, tv_onboarding_contacts_privacy,
 * rv_onboarding_contacts, tv_onboarding_contacts_empty, btn_onboarding_contacts_pick,
 * btn_onboarding_contacts_type, tv_onboarding_contacts_blocked, btn_onboarding_contacts_done, ll_onboarding_join, et_onboarding_join_code,
 * tv_onboarding_join_sharing (who sees the phone number, static),
 * btn_onboarding_join, btn_onboarding_join_skip, tv_onboarding_error,
 * progress_onboarding_busy.
 *
 * The replace-band dialog ([OnboardingUiState.confirmReplaceBand], 2026-12-10)
 * is a MaterialAlertDialog with no layout of its own.
 */
class OnboardingActivity : AppCompatActivity() {

    private val viewModel: OnboardingViewModel by viewModels { OnboardingViewModel.Factory }

    private val mode: OnboardingMode
        get() = OnboardingMode.entries.find { it.name == intent.getStringExtra(OnboardingViewModel.EXTRA_MODE) }
            ?: OnboardingMode.GATE

    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var progress: View
    private lateinit var busyProgress: View
    private lateinit var error: TextView
    private lateinit var panels: Map<OnboardingScreen, View>
    private lateinit var bandId: TextInputEditText
    private lateinit var phone: TextInputEditText
    private lateinit var joinCode: TextInputEditText
    private lateinit var inviteCode: TextView
    private lateinit var shareButton: MaterialButton
    private lateinit var inviteCreate: MaterialButton
    private lateinit var inviteDone: MaterialButton
    private lateinit var inviteHelp: View
    private lateinit var mockBandButton: MaterialButton
    private lateinit var mockTools: View
    private lateinit var contactsEmpty: View
    private lateinit var contactsDone: MaterialButton
    private lateinit var contactsPick: View
    private lateinit var contactsType: View
    private lateinit var contactsBlocked: TextView
    private lateinit var joinButton: View
    private lateinit var alreadyMember: TextView
    private lateinit var contactAdapter: ContactAdapter
    private lateinit var buttons: List<View>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        title = findViewById(R.id.tv_onboarding_title)
        subtitle = findViewById(R.id.tv_onboarding_subtitle)
        progress = findViewById(R.id.progress_onboarding)
        busyProgress = findViewById(R.id.progress_onboarding_busy)
        error = findViewById(R.id.tv_onboarding_error)
        bandId = findViewById(R.id.et_onboarding_band_id)
        phone = findViewById(R.id.et_onboarding_phone)
        joinCode = findViewById(R.id.et_onboarding_join_code)
        inviteCode = findViewById(R.id.tv_onboarding_invite_code)
        shareButton = findViewById(R.id.btn_onboarding_share)
        inviteCreate = findViewById(R.id.btn_onboarding_invite_create)
        inviteDone = findViewById(R.id.btn_onboarding_invite_done)
        inviteHelp = findViewById(R.id.tv_onboarding_invite_help)
        mockBandButton = findViewById(R.id.btn_onboarding_mock_band)
        mockTools = findViewById(R.id.ll_onboarding_mock_tools)
        contactsEmpty = findViewById(R.id.tv_onboarding_contacts_empty)
        contactsDone = findViewById(R.id.btn_onboarding_contacts_done)
        contactsBlocked = findViewById(R.id.tv_onboarding_contacts_blocked)
        joinButton = findViewById(R.id.btn_onboarding_join)
        alreadyMember = findViewById(R.id.tv_onboarding_join_already_member)
        // The Safety tab's rows, remove only; the confirmation is its dialog too.
        contactAdapter = ContactAdapter(
            onEditClicked = null,
            onDeleteClicked = ::confirmRemove
        )
        findViewById<RecyclerView>(R.id.rv_onboarding_contacts).adapter = contactAdapter
        panels = mapOf(
            OnboardingScreen.FAILED to findViewById(R.id.ll_onboarding_failed),
            OnboardingScreen.ROLE to findViewById(R.id.ll_onboarding_role),
            OnboardingScreen.PHONE to findViewById(R.id.ll_onboarding_phone),
            OnboardingScreen.PAIR_BAND to findViewById(R.id.ll_onboarding_pair),
            OnboardingScreen.INVITE to findViewById(R.id.ll_onboarding_invite),
            OnboardingScreen.CONTACTS to findViewById(R.id.ll_onboarding_contacts),
            OnboardingScreen.JOIN to findViewById(R.id.ll_onboarding_join)
        )

        val click = { id: Int, action: () -> Unit ->
            findViewById<View>(id).also { it.setOnClickListener { action() } }
        }
        buttons = listOf(
            click(R.id.btn_onboarding_retry, viewModel::onRetryClicked),
            click(R.id.btn_onboarding_role_wearer) { viewModel.onRoleChosen(UserRole.WEARER) },
            click(R.id.btn_onboarding_role_guardian) { viewModel.onRoleChosen(UserRole.GUARDIAN) },
            click(R.id.btn_onboarding_phone_continue, viewModel::onPhoneContinueClicked),
            click(R.id.btn_onboarding_phone_skip, viewModel::onPhoneSkipClicked),
            click(R.id.btn_onboarding_pair, viewModel::onPairClicked),
            click(R.id.btn_onboarding_mock_band, viewModel::onUseMockBandClicked),
            click(R.id.btn_onboarding_reset_mock_band, viewModel::onResetMockBandClicked),
            click(R.id.btn_onboarding_open_mock_sender, viewModel::onOpenMockSenderClicked),
            click(R.id.btn_onboarding_share, viewModel::onShareInviteClicked),
            click(R.id.btn_onboarding_invite_create, viewModel::onCreateInviteClicked),
            click(R.id.btn_onboarding_invite_done, viewModel::onInviteDoneClicked),
            click(R.id.btn_onboarding_contacts_done, viewModel::onContactsDoneClicked),
            click(R.id.btn_onboarding_join, viewModel::onJoinClicked),
            click(R.id.btn_onboarding_join_skip, viewModel::onSkipJoinClicked)
        )
        // Off while busy, and also at 3 contacts: rendered on their own.
        contactsPick = click(R.id.btn_onboarding_contacts_pick, viewModel::onPickContactClicked)
        contactsType = click(R.id.btn_onboarding_contacts_type, viewModel::onTypeContactClicked)

        // Seeded once from state, then the fields are the source of what is typed.
        val initial = viewModel.uiState.value
        bandId.setText(initial.bandIdText)
        joinCode.setText(initial.joinCode)
        bandId.doAfterTextChanged { viewModel.onBandIdChanged(it?.toString().orEmpty()) }
        phone.setText(initial.phoneText)
        phone.doAfterTextChanged { viewModel.onPhoneChanged(it?.toString().orEmpty()) }
        // Shown as XXXX-XXXX while it is typed (InviteCode.asTyped). Setting the
        // tidied text runs this once more, with nothing left to change.
        joinCode.doAfterTextChanged { editable ->
            val typed = editable?.toString().orEmpty()
            val shown = InviteCode.asTyped(typed)
            if (shown != typed) {
                joinCode.setText(shown)
                joinCode.setSelection(shown.length)
            } else {
                viewModel.onJoinCodeChanged(shown)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!viewModel.onBack()) finish()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.uiState.collect(::render) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.events.collect(::handleEvent) }
        }
    }

    private fun render(state: OnboardingUiState) {
        val (titleRes, subtitleRes) = when (state.screen) {
            OnboardingScreen.CHECKING, OnboardingScreen.FAILED ->
                R.string.title_onboarding_checking to null
            OnboardingScreen.ROLE -> R.string.title_onboarding_role to R.string.subtitle_onboarding_role
            OnboardingScreen.PHONE -> R.string.title_onboarding_phone to R.string.subtitle_onboarding_phone
            OnboardingScreen.PAIR_BAND -> R.string.title_onboarding_pair to R.string.subtitle_onboarding_pair
            OnboardingScreen.INVITE -> R.string.title_onboarding_invite to R.string.subtitle_onboarding_invite
            OnboardingScreen.CONTACTS -> R.string.title_onboarding_contacts to R.string.subtitle_onboarding_contacts
            OnboardingScreen.JOIN -> R.string.title_onboarding_join to R.string.subtitle_onboarding_join
        }
        title.setText(titleRes)
        subtitle.isVisible = subtitleRes != null
        subtitleRes?.let(subtitle::setText)

        progress.isVisible = state.screen == OnboardingScreen.CHECKING
        panels.forEach { (screen, panel) -> panel.isVisible = screen == state.screen }

        busyProgress.isVisible = state.isBusy && state.screen != OnboardingScreen.CHECKING
        buttons.forEach { it.isEnabled = !state.isBusy }

        mockBandButton.isVisible = state.isMockBandAvailable
        mockTools.isVisible = state.isMockBandAvailable
        inviteCode.text = state.inviteCodeDisplay.orEmpty()
        shareButton.isVisible = state.inviteCode != null
        // No code until "Create invite" is tapped (2026-12-10); then Done.
        val hasCode = state.inviteCode != null
        inviteCreate.isVisible = !hasCode
        inviteCreate.setText(
            if (state.errorMessage != null) R.string.btn_onboarding_retry else R.string.btn_onboarding_invite_create
        )
        inviteHelp.isVisible = hasCode
        inviteDone.setText(if (hasCode) R.string.btn_onboarding_done else R.string.btn_onboarding_contacts_skip)
        contactAdapter.submitList(state.contactRows)
        contactsEmpty.isVisible = state.contacts.isEmpty()
        val block = state.contactsAddBlock
        contactsPick.isEnabled = !state.isBusy && block == null
        contactsType.isEnabled = !state.isBusy && block == null
        contactsBlocked.isVisible = block != null
        contactsBlocked.text = block?.let { ContactAdapter.wordingOf(resources, it) }
        contactsDone.setText(
            if (state.contactsButtonSkips) R.string.btn_onboarding_contacts_skip
            else R.string.btn_onboarding_contacts_continue
        )
        // The mock band's id lands in the field when it is used.
        if (bandId.text?.toString() != state.bandIdText && !bandId.hasFocus()) bandId.setText(state.bandIdText)
        // The stored or suggested number lands in the field when the step opens.
        if (phone.text?.toString() != state.phoneText && !phone.hasFocus()) phone.setText(state.phoneText)

        error.isVisible = state.errorMessage != null
        error.text = state.errorMessage.orEmpty()

        // Already in the Circle this code is for: no Join, a line instead.
        joinButton.isVisible = state.alreadyMemberNotice == null
        alreadyMember.isVisible = state.alreadyMemberNotice != null
        alreadyMember.text = state.alreadyMemberNotice.orEmpty()

        renderReplaceDialog(state.confirmReplaceBand)
    }

    /**
     * The dialog goes with the Activity without counting as a Cancel, so a
     * recreated screen (a theme change) shows it again from state.
     */
    override fun onDestroy() {
        replaceDialog?.setOnDismissListener(null)
        replaceDialog?.dismiss()
        replaceDialog = null
        super.onDestroy()
    }

    /** The open replace-band dialog, so a re-render never opens a second. */
    private var replaceDialog: AlertDialog? = null

    /**
     * Pairing another band ends the worn band's Circle: asked first. Cancel
     * and any other dismissal pair nothing; the ViewModel ignores the
     * dismissal that follows a confirm.
     */
    private fun renderReplaceDialog(show: Boolean) {
        if (!show) {
            replaceDialog?.dismiss()
            replaceDialog = null
            return
        }
        if (replaceDialog != null) return
        replaceDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_replace_band_title)
            .setMessage(R.string.dialog_replace_band_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_replace_band) { _, _ -> viewModel.onReplaceBandConfirmed() }
            .setOnDismissListener {
                replaceDialog = null
                viewModel.onReplaceBandDismissed()
            }
            .show()
    }

    private fun handleEvent(event: OnboardingEvent) {
        when (event) {
            OnboardingEvent.Finish -> leave()
            is OnboardingEvent.ShowMessage -> Toast.makeText(this, event.text, Toast.LENGTH_SHORT).show()
            is OnboardingEvent.ShowBriefMessage ->
                Snackbar.make(findViewById(android.R.id.content), event.text, Snackbar.LENGTH_LONG).show()
            // Debug builds only: the ViewModel sends it only when there is a mock band.
            OnboardingEvent.OpenMockSender -> startActivity(MockSenderLink.intent(packageName))
            is OnboardingEvent.ShowContactEditor ->
                ContactDialogs.showEditor(this, contact = event.contact, onSave = viewModel::onContactSubmitted)
            OnboardingEvent.LaunchContactPicker -> launchPicker()
            is OnboardingEvent.ShareInvite -> {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, event.text)
                }
                startActivity(Intent.createChooser(send, getString(R.string.btn_onboarding_share)))
            }
        }
    }

    /** Registered before the Activity starts, as the Activity Result API requires. */
    private val pickContact: ActivityResultLauncher<Unit> =
        registerForActivityResult(PhoneContactPicker.Contract()) { uri -> onPicked(uri) }

    private fun launchPicker() {
        try {
            pickContact.launch(Unit)
        } catch (e: ActivityNotFoundException) {
            viewModel.onPickerUnavailable()
        }
    }

    /** Only the name and the number leave here; the URI is dropped. */
    private fun onPicked(uri: Uri?) {
        if (uri == null) return
        val picked = PhoneContactPicker.read(contentResolver, uri)
        if (picked == null) viewModel.onPickFailed() else viewModel.onContactPicked(picked.name, picked.phone)
    }

    private fun confirmRemove(contact: EmergencyContact) {
        ContactDialogs.confirmDelete(this, contact) { viewModel.onRemoveContactConfirmed(contact.id) }
    }

    /**
     * The gate mode hands back to Home with the task cleared, so Home's gate
     * reads the account again and Back cannot return here. The other modes
     * were opened over the tabs and simply close.
     */
    private fun leave() {
        if (mode == OnboardingMode.GATE) {
            startActivity(
                Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
            )
        }
        finish()
    }

    companion object {
        /** Opens onboarding in [mode]; the gate mode uses a plain Intent from Home. */
        fun intent(context: Context, mode: OnboardingMode): Intent =
            Intent(context, OnboardingActivity::class.java)
                .putExtra(OnboardingViewModel.EXTRA_MODE, mode.name)
    }
}
