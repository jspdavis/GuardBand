package com.example.guardband.ui.contacts

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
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
import com.example.guardband.ui.avatar.AvatarImage
import com.example.guardband.ui.home.HomeViewModel
import com.example.guardband.ui.onboarding.OnboardingActivity
import com.example.guardband.ui.onboarding.OnboardingMode
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/**
 * Safety tab (2026-12-09): the up to three people the band texts when its
 * wearer presses the panic button (FR-05, FR-06).
 *
 * The header says "n of 3 contacts"; with none, the empty state says what a
 * contact receives. Two buttons add one: **Pick from contacts** (the system
 * picker, [PhoneContactPicker], no permission) and **Add manually**. Both
 * open the same editor, which shows the number as it will be stored. With
 * three stored the buttons are off and one line says why
 * ([ContactsUiState.addBlock]). A row the band does not text says so.
 * Hold a row for its dialog (Edit contact, Delete contact); a tap does
 * nothing. Delete contact still asks once more before it deletes.
 *
 * Search, the relationship filters, the Emergency star and the Assigned
 * guardian card were removed on 2026-12-09.
 *
 * **The Stitch safety_* mockups (2026-12-12)** restyle all of it: the title
 * with the bell and the gear on one row; the Circles list starts with you
 * (the Wearer), each guardian carries a Primary or Guardian badge and, held,
 * opens a member dialog (Make primary or Remove primary status, Remove from
 * circle) in place of the row's switch and trash; a contact is a card of its
 * own and, held, opens a contact dialog (Edit contact, Delete contact) in
 * place of the more menu and the hold-to-delete; Watching is a card per Circle with View Map, Leave Circle
 * and Step down as Primary, then Join another circle; and "No band paired
 * yet" has its own line on Circles and on Contacts. Add from your Circle
 * (Stitch safety_contacts_add_from_circle_dialog) is a dialog that picks
 * several guardians at once, each with a photo, a checkbox or an Added pill,
 * and saves them with no editor ([showCirclePicker], [CirclePick]); it was a
 * one-pick list into the editor before.
 *
 * **A wearer's Circle lives here too (2026-12-10)**, in place of Manage
 * Circle: the Circles section (each guardian with a role badge and a
 * dialog to make it primary or remove it), the invite controls, and "Add from your Circle" for the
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
    private lateinit var tvNoBandBody: TextView
    private lateinit var btnJoinSomeone: View
    private lateinit var tvGuardingCount: TextView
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

        view.findViewById<View>(R.id.ib_contacts_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        view.findViewById<View>(R.id.ib_contacts_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }

        tvCount      = view.findViewById(R.id.tv_contacts_count)
        llNoBand     = view.findViewById(R.id.ll_safety_no_band)
        tvNoBandBody = view.findViewById(R.id.tv_safety_no_band_body)
        btnJoinSomeone = view.findViewById(R.id.btn_safety_join_someone)
        btnJoinSomeone.setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.JOIN))
        }
        tvGuardingCount = view.findViewById(R.id.tv_safety_guarding_count)
        view.findViewById<View>(R.id.btn_safety_join_another).setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.JOIN))
        }
        llTexted     = view.findViewById(R.id.ll_safety_texted)
        llGuarding   = view.findViewById(R.id.ll_safety_guarding)
        view.findViewById<View>(R.id.btn_safety_pair).setOnClickListener {
            startActivity(OnboardingActivity.intent(requireContext(), OnboardingMode.PAIR))
        }
        guardedAdapter = GuardedAdapter(
            onViewMapClicked = { row -> row.bandId?.let { homeViewModel.onViewCircleOnTrack(row.circleId, it) } },
            onLeaveClicked = ::confirmLeave,
            onStepDownClicked = { circleViewModel.onStepDownClicked(it.circleId) }
        )
        view.findViewById<RecyclerView>(R.id.rv_safety_guarding).adapter = guardedAdapter
        progressBar  = view.findViewById(R.id.progress_contacts)
        llEmpty      = view.findViewById(R.id.ll_contacts_empty)
        btnPick      = view.findViewById(R.id.btn_contacts_pick)
        btnType      = view.findViewById(R.id.btn_contacts_type)
        tvAddBlocked = view.findViewById(R.id.tv_contacts_add_blocked)

        // A hold opens the contact dialog; a tap does nothing (2026-12-12).
        // onDeleteClicked serves only a more button, which this row has not.
        adapter = ContactAdapter(
            onEditClicked     = null,
            onDeleteClicked   = ::confirmDelete,
            onItemLongClicked = ::showContactDialog,
            layout            = R.layout.item_safety_contact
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
        watcherAdapter = WatcherAdapter(onRowHeld = ::showMemberDialog)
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
        // The no-band card says what pairing gives on each section.
        tvNoBandBody.setText(
            if (section == SafetySection.CONTACTS) R.string.label_safety_no_band_contacts
            else R.string.label_safety_no_band
        )
        btnJoinSomeone.isVisible = section == SafetySection.CIRCLES
        llWatchers.isVisible = panels.watchers
        llTexted.isVisible = panels.texted
        llGuarding.isVisible = panels.guarding
        llWatchingEmpty.isVisible = panels.watchingEmpty && !circle.isLoading
        updateWatchingVisible()
    }

    /**
     * The guarded bands are read only while Watching is on screen
     * ([SafetyCircleViewModel.setWatchingVisible]): the section picked, the
     * tab shown (the host hides tabs, which leaves them resumed) and the
     * Fragment started.
     */
    private fun updateWatchingVisible() {
        if (view == null) return
        circleViewModel.setWatchingVisible(started && !isHidden && section == SafetySection.WATCHING)
    }

    /** Set in onStart and onStop: the lifecycle reaches STARTED only after onStart returns. */
    private var started = false

    override fun onStart() {
        super.onStart()
        started = true
        updateWatchingVisible()
    }

    override fun onStop() {
        super.onStop()
        started = false
        updateWatchingVisible()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        updateWatchingVisible()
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
        watcherAdapter.submitList(state.memberRows)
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
        tvGuardingCount.text = resources.getQuantityString(
            R.plurals.label_safety_watching_count, state.guardedRows.size, state.guardedRows.size
        )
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

    /**
     * Add from your Circle (Stitch safety_contacts_add_from_circle_dialog,
     * 2026-12-12): the guardians who shared a number, several picked at once
     * up to the room left ([CirclePick]); one already a contact is dimmed
     * and says Added. Add saves the picks as they are
     * ([ContactsViewModel.onCircleMembersPicked]); each can be edited after.
     * The picked uids are the dialog's own view state.
     */
    private fun showCirclePicker(candidates: List<CircleCandidate>) {
        val content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_safety_from_circle, null)
        val list = content.findViewById<LinearLayout>(R.id.ll_from_circle_members)
        val tvFull = content.findViewById<TextView>(R.id.tv_from_circle_full)
        val btnAdd = content.findViewById<MaterialButton>(R.id.btn_from_circle_add)
        tvFull.text = getString(R.string.label_from_circle_full, SafetyContactRules.MAX_CONTACTS)

        val contacts = viewModel.uiState.value.contacts
        val picked = mutableSetOf<String>()
        val avatars = mutableListOf<AvatarImage>()
        val rowViews = candidates.map { candidate ->
            val row = LayoutInflater.from(requireContext()).inflate(R.layout.item_safety_from_circle, list, false)
            val avatar = AvatarImage(
                row.findViewById(R.id.iv_from_circle_avatar),
                row.findViewById(R.id.tv_from_circle_initials)
            )
            avatar.show(candidate.face.photoUrl, candidate.face.initials.ifBlank { ContactNames.initials(candidate.name) })
            avatars += avatar
            row.findViewById<TextView>(R.id.tv_from_circle_name).text =
                candidate.name.ifBlank { getString(R.string.label_track_wearer_unknown) }
            row.findViewById<TextView>(R.id.tv_from_circle_phone).text = PhoneDisplay.format(candidate.phone)
            list.addView(row)
            row
        }

        fun render() {
            val rows = CirclePick.rows(candidates, contacts, picked)
            rows.forEachIndexed { i, pickRow -> bindCirclePickRow(rowViews[i], pickRow) }
            val count = CirclePick.picked(rows).size
            btnAdd.isEnabled = count > 0
            btnAdd.text = if (count > 0) getString(R.string.btn_from_circle_add, count)
            else getString(R.string.btn_from_circle_add_none)
            tvFull.isVisible = CirclePick.isFull(rows, contacts)
        }

        rowViews.forEachIndexed { i, row ->
            row.setOnClickListener {
                val uid = candidates[i].uid
                if (!picked.remove(uid)) picked += uid
                render()
            }
        }
        render()

        val dialog = MaterialAlertDialogBuilder(requireContext()).setView(content).create()
        content.findViewById<View>(R.id.ib_from_circle_close).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_from_circle_cancel).setOnClickListener { dialog.dismiss() }
        btnAdd.setOnClickListener {
            val rows = CirclePick.rows(candidates, contacts, picked)
            viewModel.onCircleMembersPicked(CirclePick.picked(rows))
            dialog.dismiss()
        }
        dialog.setOnDismissListener { avatars.forEach { it.dispose() } }
        // The card draws its own surface, ring and corners (bg_dialog_card_ringed).
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    /** One guardian's row in [showCirclePicker]: picked, free, off (no room) or Added. */
    private fun bindCirclePickRow(row: View, pickRow: CirclePickRow) {
        val checkBox = row.findViewById<MaterialCheckBox>(R.id.cb_from_circle)
        val added = row.findViewById<View>(R.id.tv_from_circle_added)
        checkBox.isVisible = !pickRow.added
        checkBox.isChecked = pickRow.checked
        checkBox.isEnabled = pickRow.enabled
        added.isVisible = pickRow.added
        row.setBackgroundResource(
            if (pickRow.checked) R.drawable.bg_circle_pick_row_selected else R.drawable.bg_circle_pick_row
        )
        row.isEnabled = pickRow.enabled
        row.isClickable = pickRow.enabled
        row.alpha = when {
            pickRow.added -> ADDED_ROW_ALPHA
            !pickRow.enabled -> OFF_ROW_ALPHA
            else -> 1f
        }

        val name = row.findViewById<TextView>(R.id.tv_from_circle_name).text
        val phone = row.findViewById<TextView>(R.id.tv_from_circle_phone).text
        if (pickRow.added) {
            row.contentDescription = getString(R.string.cd_from_circle_added, name, phone)
            ViewCompat.setAccessibilityDelegate(row, null)
        } else {
            row.contentDescription = "$name, $phone"
            ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = CheckBox::class.java.name
                    info.isCheckable = true
                    info.isChecked = pickRow.checked
                }
            })
        }
    }

    // ── The member and contact dialogs (Stitch, 2026-12-12) ─────────────────

    /**
     * A guardian's dialog: the face, the name and the badge, then Make
     * primary or Remove primary status, and Remove from circle (which asks
     * once more). Make primary is off, with the reason, while three are
     * primary.
     */
    private fun showMemberDialog(row: WatcherRow) {
        if (row.isWearer) return
        val content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_safety_member, null)
        val name = row.name.ifBlank { getString(R.string.label_track_wearer_unknown) }
        val avatar = AvatarImage(
            content.findViewById(R.id.iv_safety_member_avatar),
            content.findViewById(R.id.tv_safety_member_initials)
        )
        avatar.show(row.face.photoUrl, row.face.initials)
        RoleBadge.ring(content.findViewById(R.id.view_safety_member_ring), strong = false)
        content.findViewById<TextView>(R.id.tv_safety_member_name).text = name
        RoleBadge.bindMember(
            content.findViewById(R.id.ll_safety_member_badge),
            content.findViewById<ImageView>(R.id.iv_safety_member_badge_icon),
            content.findViewById(R.id.tv_safety_member_badge),
            row
        )
        content.findViewById<TextView>(R.id.tv_safety_member_message).text =
            getString(R.string.label_safety_member_manage, name)

        val primary = content.findViewById<MaterialButton>(R.id.btn_safety_member_primary)
        primary.setText(if (row.isPrimary) R.string.btn_safety_remove_primary else R.string.btn_safety_make_primary)
        primary.isEnabled = row.primaryEnabled
        content.findViewById<View>(R.id.tv_safety_member_full).isVisible = !row.primaryEnabled

        val dialog = MaterialAlertDialogBuilder(requireContext()).setView(content).create()
        content.findViewById<View>(R.id.ib_safety_member_close).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_safety_member_cancel).setOnClickListener { dialog.dismiss() }
        primary.setOnClickListener {
            circleViewModel.onPrimaryToggled(row.uid, !row.isPrimary)
            dialog.dismiss()
        }
        content.findViewById<View>(R.id.btn_safety_member_remove).setOnClickListener {
            dialog.dismiss()
            confirmRemoveWatcher(row)
        }
        dialog.setOnDismissListener { avatar.dispose() }
        // The card draws its own surface, outline and corners (bg_dialog_card).
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }

    /** A contact's dialog: Edit contact (the editor) or Delete contact (which asks once more). */
    private fun showContactDialog(contact: EmergencyContact) {
        val content = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_safety_contact, null)
        content.findViewById<TextView>(R.id.tv_safety_contact_initials).text = ContactNames.initials(contact.name)
        content.findViewById<TextView>(R.id.tv_safety_contact_name).text = contact.name
        content.findViewById<TextView>(R.id.tv_safety_contact_phone).text = PhoneDisplay.format(contact.phone)

        val dialog = MaterialAlertDialogBuilder(requireContext()).setView(content).create()
        content.findViewById<View>(R.id.ib_safety_contact_close).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_safety_contact_cancel).setOnClickListener { dialog.dismiss() }
        content.findViewById<View>(R.id.btn_safety_contact_edit).setOnClickListener {
            dialog.dismiss()
            viewModel.onEditClicked(contact)
        }
        content.findViewById<View>(R.id.btn_safety_contact_delete).setOnClickListener {
            dialog.dismiss()
            confirmDelete(contact)
        }
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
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

        /** Add from your Circle: a guardian already a contact (the mockup's 65%), and one with no room. */
        const val ADDED_ROW_ALPHA = 0.65f
        const val OFF_ROW_ALPHA = 0.5f
    }
}
