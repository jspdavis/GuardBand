package com.example.guardband.ui.contacts

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.SafetyContactRules
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.onboarding.OnboardingActivity
import com.example.guardband.ui.onboarding.OnboardingMode
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/**
 * Safety tab (2026-12-09): the up to three people the band texts when its
 * wearer presses the panic button (FR-05, FR-06).
 *
 * The header says "n of 3 contacts"; with none, the empty state says what a
 * contact receives. Two buttons add one: **Pick from contacts** (the system
 * picker, [PhoneContactPicker], no permission) and **Type a number**. Both
 * open the same editor, which shows the number as it will be stored. With
 * three stored the buttons are off and one line says why
 * ([ContactsUiState.addBlock]). A row the band does not text says so.
 * Tap a row to edit it; the trash icon or a long-press deletes it, after a
 * confirmation.
 *
 * Search, the relationship filters, the Emergency star and the Assigned
 * guardian card were removed on 2026-12-09.
 *
 * **A wearer's Circle lives here too (2026-12-10)**, in place of Manage
 * Circle: the Circles section (each guardian with a Primary switch
 * and Remove), the invite controls, and "Add from your Circle" for the
 * texted list ([SafetyCircleViewModel]). There is no Delete Circle.
 *
 * **Three pills, one section at a time (2026-12-11):** Circles, Contacts
 * and Watching ([SafetySection]); [SafetyPanels] decides what each shows.
 * The pick is view state, kept across a view recreation; a tap elsewhere
 * that wants a section (the Device tab's contacts row, Track's contact
 * prompt and Manage) asks through [HomeViewModel.safetySection].
 *
 * View ids: see fragment_contacts.xml's header comment.
 */
class ContactsFragment : Fragment(R.layout.fragment_contacts) {

    private lateinit var tvCount: TextView
    private lateinit var llNoBand: View
    private lateinit var llTexted: View
    private lateinit var llGuarding: View
    private lateinit var guardedAdapter: GuardedAdapter
    private lateinit var progressBar: ProgressBar
    private lateinit var llEmpty: LinearLayout
    private lateinit var btnPick: MaterialButton
    private lateinit var btnType: MaterialButton
    private lateinit var tvAddBlocked: TextView
    private lateinit var adapter: ContactAdapter
    private lateinit var btnFromCircle: MaterialButton
    private lateinit var tvCircleSnapshot: TextView
    private lateinit var llWatchers: View
    private lateinit var tvWatchersNote: TextView
    private lateinit var tvWatchersEmpty: TextView
    private lateinit var watcherAdapter: WatcherAdapter
    private lateinit var tvInviteCode: TextView
    private lateinit var tvInviteExpiry: TextView
    private lateinit var tvInviteAlerts: View
    private lateinit var btnInviteCreate: MaterialButton
    private lateinit var llInviteActions: View
    private lateinit var llInviteManage: View
    private lateinit var circleButtons: List<View>
    private lateinit var llWatchingEmpty: View
    private lateinit var sectionGroup: ChipGroup

    /** The pill selected: view state, like a scroll offset. */
    private var section = SafetySection.DEFAULT

    /**
     * Host-scoped since 2026-10-27, like [AlertViewModel][com.example.guardband.ui.alert.AlertViewModel]:
     * the Device tab reads the same instance for its contacts count, so there
     * is still one contacts listener. It ends with the host (Log Out).
     */
    private val viewModel: ContactsViewModel by activityViewModels { ContactsViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }

    /** The Circle half (2026-12-10): the tab's own, so its listeners end with the tab. */
    private val circleViewModel: SafetyCircleViewModel by viewModels { SafetyCircleViewModel.Factory }

    /** Registered before the view exists, as the Activity Result API requires. */
    private val pickContact: ActivityResultLauncher<Unit> =
        registerForActivityResult(PhoneContactPicker.Contract()) { uri -> onPicked(uri) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        section = SafetySection.fromName(savedInstanceState?.getString(STATE_SECTION))
        sectionGroup = view.findViewById(R.id.cg_safety_sections)
        sectionGroup.check(chipOf(section))
        sectionGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val picked = checkedIds.firstOrNull()?.let(::sectionOf) ?: return@setOnCheckedStateChangeListener
            if (picked != section) {
                section = picked
                renderPanels()
            }
        }
        llWatchingEmpty = view.findViewById(R.id.ll_safety_watching_empty)
        view.findViewById<View>(R.id.btn_safety_join).setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.JOIN))
        }

        view.findViewById<ImageButton>(R.id.ib_contacts_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        view.findViewById<ImageButton>(R.id.ib_contacts_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }

        tvCount      = view.findViewById(R.id.tv_contacts_count)
        llNoBand     = view.findViewById(R.id.ll_safety_no_band)
        llTexted     = view.findViewById(R.id.ll_safety_texted)
        llGuarding   = view.findViewById(R.id.ll_safety_guarding)
        view.findViewById<View>(R.id.btn_safety_pair).setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.PAIR))
        }
        guardedAdapter = GuardedAdapter(
            onLeaveClicked = ::confirmLeave,
            onStepDownClicked = { circleViewModel.onStepDownClicked(it.circleId) }
        )
        view.findViewById<RecyclerView>(R.id.rv_safety_guarding).adapter = guardedAdapter
        progressBar  = view.findViewById(R.id.progress_contacts)
        llEmpty      = view.findViewById(R.id.ll_contacts_empty)
        btnPick      = view.findViewById(R.id.btn_contacts_pick)
        btnType      = view.findViewById(R.id.btn_contacts_type)
        tvAddBlocked = view.findViewById(R.id.tv_contacts_add_blocked)

        adapter = ContactAdapter(
            onEditClicked     = viewModel::onEditClicked,
            onDeleteClicked   = ::confirmDelete,
            onItemLongClicked = ::confirmDelete
        )
        view.findViewById<RecyclerView>(R.id.rv_contacts).adapter = adapter

        btnPick.setOnClickListener { viewModel.onPickClicked() }
        btnType.setOnClickListener { viewModel.onTypeClicked() }

        btnFromCircle = view.findViewById(R.id.btn_contacts_from_circle)
        tvCircleSnapshot = view.findViewById(R.id.tv_contacts_circle_snapshot)
        btnFromCircle.setOnClickListener { circleViewModel.onAddFromCircleClicked() }

        llWatchers = view.findViewById(R.id.ll_safety_watchers)
        tvWatchersNote = view.findViewById(R.id.tv_safety_watchers_note)
        tvWatchersEmpty = view.findViewById(R.id.tv_safety_watchers_empty)
        watcherAdapter = WatcherAdapter(
            onPrimaryToggled = { row, primary -> circleViewModel.onPrimaryToggled(row.uid, primary) },
            onRemoveClicked = ::confirmRemoveWatcher
        )
        view.findViewById<RecyclerView>(R.id.rv_safety_watchers).adapter = watcherAdapter
        tvInviteCode = view.findViewById(R.id.tv_safety_invite_code)
        tvInviteExpiry = view.findViewById(R.id.tv_safety_invite_expiry)
        tvInviteAlerts = view.findViewById(R.id.tv_safety_invite_alerts)
        btnInviteCreate = view.findViewById(R.id.btn_safety_invite_create)
        llInviteActions = view.findViewById(R.id.ll_safety_invite_actions)
        llInviteManage = view.findViewById(R.id.ll_safety_invite_manage)
        val click = { id: Int, action: () -> Unit ->
            view.findViewById<View>(id).also { it.setOnClickListener { action() } }
        }
        circleButtons = listOf(
            click(R.id.btn_safety_invite_create, circleViewModel::onCreateInviteClicked),
            click(R.id.btn_safety_invite_share, circleViewModel::onShareInviteClicked),
            click(R.id.btn_safety_invite_copy, circleViewModel::onCopyInviteClicked),
            click(R.id.btn_safety_invite_regen, circleViewModel::onRegenerateInviteClicked),
            click(R.id.btn_safety_invite_revoke, circleViewModel::onRevokeInviteClicked)
        )

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                circleViewModel.uiState.collect { renderCircle(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                circleViewModel.events.collect(::handleCircleEvent)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                homeViewModel.safetySection.collect { asked ->
                    if (asked == null) return@collect
                    showSection(asked)
                    homeViewModel.onSafetySectionShown()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SECTION, section.name)
    }

    // ── Sections ──────────────────────────────────────────────────────────────

    private fun showSection(asked: SafetySection) {
        section = asked
        if (sectionGroup.checkedChipId != chipOf(asked)) sectionGroup.check(chipOf(asked))
        renderPanels()
    }

    /** The panels of the selected pill, from both reads' latest state. */
    private fun renderPanels() {
        val contacts = viewModel.uiState.value
        val circle = circleViewModel.uiState.value
        val panels = SafetyPanels.of(
            section = section,
            wearsNoBand = contacts.showNoBand,
            hasContacts = contacts.contacts.isNotEmpty(),
            ownCircle = circle.showWatchers,
            guardsAny = circle.showGuarding
        )
        llNoBand.isVisible = panels.noBand
        llWatchers.isVisible = panels.watchers
        llTexted.isVisible = panels.texted
        llGuarding.isVisible = panels.guarding
        llWatchingEmpty.isVisible = panels.watchingEmpty && !circle.isLoading
    }

    private fun sectionOf(chipId: Int): SafetySection? = when (chipId) {
        R.id.chip_safety_circles -> SafetySection.CIRCLES
        R.id.chip_safety_contacts -> SafetySection.CONTACTS
        R.id.chip_safety_watching -> SafetySection.WATCHING
        else -> null
    }

    private fun chipOf(section: SafetySection): Int = when (section) {
        SafetySection.CIRCLES -> R.id.chip_safety_circles
        SafetySection.CONTACTS -> R.id.chip_safety_contacts
        SafetySection.WATCHING -> R.id.chip_safety_watching
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private fun render(state: ContactsUiState) {
        progressBar.isVisible = state.isLoading || state.isMutating

        tvCount.isVisible = !state.isLoading
        tvCount.text = getString(R.string.label_contacts_count, state.count, SafetyContactRules.MAX_CONTACTS)

        // Which panels show is the selected pill's (SafetyPanels).
        renderPanels()
        llEmpty.isVisible = state.showEmpty

        btnPick.isEnabled = state.canAdd
        btnType.isEnabled = state.canAdd
        val block = state.addBlock
        tvAddBlocked.isVisible = block != null && !state.isLoading
        tvAddBlocked.text = block?.let { ContactAdapter.wordingOf(resources, it) }

        adapter.submitList(state.rows)
        renderFromCircle()
    }

    /** Circles (who watches over you, the invite) and Watching; [renderPanels] picks which shows. */
    private fun renderCircle(state: SafetyCircleUiState) {
        renderPanels()
        watcherAdapter.isMutating = state.isMutating
        watcherAdapter.submitList(state.watchers)
        tvWatchersEmpty.isVisible = state.watchers.isEmpty() && !state.isLoading
        tvWatchersNote.isVisible = state.watchers.isNotEmpty()
        tvWatchersNote.setText(
            if (state.primaryFull) R.string.label_safety_watchers_full else R.string.label_safety_watchers_note
        )

        // Only beside a code that can still be shared.
        tvInviteAlerts.isVisible = state.invite is InviteState.Live
        when (val invite = state.invite) {
            InviteState.None -> {
                tvInviteCode.isVisible = false
                tvInviteExpiry.isVisible = false
                btnInviteCreate.isVisible = true
                llInviteActions.isVisible = false
                llInviteManage.isVisible = false
            }
            is InviteState.Live -> {
                tvInviteCode.isVisible = true
                tvInviteCode.text = InviteCode.display(invite.code)
                tvInviteExpiry.isVisible = true
                val hours = ((invite.expiresAt - state.nowMillis) / 3_600_000L).toInt()
                tvInviteExpiry.text = if (hours >= 1) getString(R.string.label_circle_invite_expires_in, hours)
                else getString(R.string.label_circle_invite_expires_soon)
                btnInviteCreate.isVisible = false
                llInviteActions.isVisible = true
                llInviteManage.isVisible = true
            }
            is InviteState.Expired -> {
                tvInviteCode.isVisible = false
                tvInviteExpiry.isVisible = true
                tvInviteExpiry.setText(R.string.label_circle_invite_expired)
                btnInviteCreate.isVisible = false
                llInviteActions.isVisible = false
                llInviteManage.isVisible = true
            }
        }
        circleButtons.forEach { it.isEnabled = !state.isMutating }
        renderFromCircle()

        guardedAdapter.isMutating = state.isMutating
        guardedAdapter.submitList(state.guardedRows)
    }

    private fun confirmLeave(row: GuardedRow) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_circle_leave_title)
            .setMessage(R.string.dialog_circle_leave_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_circle_leave) { _, _ -> circleViewModel.onLeaveConfirmed(row.circleId) }
            .show()
    }

    /** "Add from your Circle" and its copy line: a wearer with a Circle, and room for one more. */
    private fun renderFromCircle() {
        val circle = circleViewModel.uiState.value
        val contacts = viewModel.uiState.value
        val offered = circle.showWatchers
        btnFromCircle.isVisible = offered
        tvCircleSnapshot.isVisible = offered
        btnFromCircle.isEnabled = contacts.canAdd && !circle.isMutating
    }

    private fun handleCircleEvent(event: SafetyCircleEvent) {
        when (event) {
            is SafetyCircleEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()
            is SafetyCircleEvent.ShareInvite -> {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, event.text)
                }
                startActivity(Intent.createChooser(send, getString(R.string.btn_circle_share_code)))
            }
            is SafetyCircleEvent.CopyInvite -> {
                val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Circle invite code", event.code))
                Toast.makeText(requireContext(), R.string.toast_code_copied, Toast.LENGTH_SHORT).show()
            }
            is SafetyCircleEvent.PickFromCircle -> showCirclePicker(event.candidates)
        }
    }

    /** One guardian, then the usual editor on its name and number (a copy, editable). */
    private fun showCirclePicker(candidates: List<CircleCandidate>) {
        val labels = candidates.map { "${it.name.ifBlank { getString(R.string.label_track_wearer_unknown) }}  ${it.phone}" }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_pick_from_circle)
            .setItems(labels.toTypedArray()) { _, which ->
                val picked = candidates[which]
                viewModel.onContactPicked(picked.name, picked.phone)
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun confirmRemoveWatcher(row: WatcherRow) {
        val name = row.name.ifBlank { getString(R.string.label_track_wearer_unknown) }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_circle_remove_title)
            .setMessage(getString(R.string.dialog_circle_remove_message, name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_circle_remove) { _, _ -> circleViewModel.onRemoveWatcherConfirmed(row.uid) }
            .show()
    }

    private fun handleEvent(event: ContactsEvent) {
        when (event) {
            is ContactsEvent.ShowMessage ->
                Toast.makeText(requireContext(), event.text, Toast.LENGTH_SHORT).show()

            is ContactsEvent.ShowContactEditor -> showEditor(event.contact)

            ContactsEvent.LaunchContactPicker -> launchPicker()
        }
    }

    // ── The picker ────────────────────────────────────────────────────────────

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
        val picked = PhoneContactPicker.read(requireContext().contentResolver, uri)
        if (picked == null) viewModel.onPickFailed() else viewModel.onContactPicked(picked.name, picked.phone)
    }

    // Add / edit and delete: shared with onboarding (ContactDialogs).

    private fun showEditor(contact: EmergencyContact?) {
        ContactDialogs.showEditor(requireContext(), contact, onPickFromContacts = viewModel::onPickClicked) { name, phone ->
            viewModel.onEditorSubmitted(contactId = contact?.id.orEmpty(), name = name, phone = phone)
        }
    }

    private fun confirmDelete(contact: EmergencyContact) {
        ContactDialogs.confirmDelete(requireContext(), contact) {
            viewModel.onDeleteConfirmed(contact.id)
        }
    }

    private companion object {
        const val STATE_SECTION = "safety_section"
    }
}
