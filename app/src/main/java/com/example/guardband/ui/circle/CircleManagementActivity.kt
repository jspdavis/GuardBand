package com.example.guardband.ui.circle

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.repository.InviteCode
import com.example.guardband.ui.invite.InviteShareText
import com.example.guardband.ui.track.CircleMemberAdapter
import com.example.guardband.ui.track.CircleMemberUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch

/**
 * Circle Management screen: view Circle members and their monitoring statuses,
 * copy/share/regenerate the invitation code, rename the Circle, remove
 * members and delete it (the owner), or leave it (a guardian).
 *
 * **The owner alone sees the invite card** (2026-12-07): the code, Copy,
 * Share and Regenerate. A guardian sees the members and Leave circle, and no
 * invite control anywhere. The rules refuse a non-owner's invite write
 * anyway; hiding the card is so nobody is offered what they cannot do, and so
 * the app never hands a guardian the code to pass on (members can still read
 * it at the data level: database-rules.md §12).
 *
 * View ids: `tv_circle_mgmt_title`, `btn_circle_mgmt_rename`,
 * `card_circle_mgmt_invite`, `tv_circle_mgmt_code`, `btn_circle_mgmt_copy`,
 * `btn_circle_mgmt_share`, `btn_circle_mgmt_regen`, `rv_circle_mgmt_members`,
 * `btn_circle_mgmt_leave`, `btn_circle_mgmt_delete`, `tv_circle_mgmt_delete_note`.
 *
 * The owner has Delete Circle and no Leave: a Circle is built on its owner's
 * band, so it cannot be left by them or handed to someone else (2026-12-07,
 * not built; docs/circles.md §16). The note under Delete and the first delete
 * dialog say so.
 */
class CircleManagementActivity : AppCompatActivity() {

    private val circleId: String by lazy {
        intent.getStringExtra(EXTRA_CIRCLE_ID).orEmpty()
    }

    private val viewModel: CircleManagementViewModel by viewModels {
        CircleManagementViewModel.factory(circleId)
    }

    private lateinit var tvTitle: TextView
    private lateinit var btnRename: Button
    private lateinit var progress: ProgressBar
    private lateinit var errorView: View
    private lateinit var tvError: TextView
    private lateinit var contentView: View
    private lateinit var inviteCard: View
    private lateinit var tvCode: TextView
    private lateinit var tvCodeExpiry: TextView
    private lateinit var btnCopy: Button
    private lateinit var btnShare: Button
    private lateinit var btnRegen: Button
    private lateinit var tvMembersHeader: TextView
    private lateinit var btnLeave: Button
    private lateinit var btnDelete: Button
    private lateinit var tvDeleteNote: TextView

    private lateinit var memberAdapter: CircleMemberAdapter

    /** The open delete confirmation, and the [DeleteStep] it is for. */
    private var deleteDialog: AlertDialog? = null
    private var deleteDialogStep = DeleteStep.NONE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (circleId.isBlank()) {
            finish()
            return
        }
        setContentView(R.layout.activity_circle_management)

        findViewById<ImageButton>(R.id.ib_circle_mgmt_back)
            .setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        tvTitle = findViewById(R.id.tv_circle_mgmt_title)
        btnRename = findViewById(R.id.btn_circle_mgmt_rename)
        progress = findViewById(R.id.progress_circle_mgmt)
        errorView = findViewById(R.id.ll_circle_mgmt_error)
        tvError = findViewById(R.id.tv_circle_mgmt_error)
        contentView = findViewById(R.id.sv_circle_mgmt_content)
        inviteCard = findViewById(R.id.card_circle_mgmt_invite)
        tvCode = findViewById(R.id.tv_circle_mgmt_code)
        tvCodeExpiry = findViewById(R.id.tv_circle_mgmt_code_expiry)
        btnCopy = findViewById(R.id.btn_circle_mgmt_copy)
        btnShare = findViewById(R.id.btn_circle_mgmt_share)
        btnRegen = findViewById(R.id.btn_circle_mgmt_regen)
        tvMembersHeader = findViewById(R.id.tv_circle_mgmt_members_header)
        btnLeave = findViewById(R.id.btn_circle_mgmt_leave)
        btnDelete = findViewById(R.id.btn_circle_mgmt_delete)
        tvDeleteNote = findViewById(R.id.tv_circle_mgmt_delete_note)

        findViewById<Button>(R.id.btn_circle_mgmt_retry)
            .setOnClickListener { viewModel.onRetryClicked() }

        memberAdapter = CircleMemberAdapter(
            onMemberClick = { },
            onRemoveClick = { member -> confirmRemoveMember(member) }
        )
        findViewById<RecyclerView>(R.id.rv_circle_mgmt_members).adapter = memberAdapter

        btnRename.setOnClickListener { showRenameDialog() }
        btnCopy.setOnClickListener { copyCode() }
        btnShare.setOnClickListener { shareCode() }
        btnRegen.setOnClickListener { viewModel.onRegenerateInviteCode() }
        btnLeave.setOnClickListener { confirmLeaveCircle() }
        btnDelete.setOnClickListener { viewModel.onDeleteCircleClicked() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
    }

    private fun render(state: CircleManagementUiState) {
        progress.isVisible = state.isLoading || state.isMutating
        val hasError = !state.isLoading && state.errorMessage != null && state.members.isEmpty()
        errorView.isVisible = hasError
        if (hasError) tvError.text = state.errorMessage
        contentView.isVisible = !state.isLoading && !hasError

        val circle = state.circle
        tvTitle.text = circle?.name?.takeIf { it.isNotBlank() }
            ?: getString(R.string.title_circle_management)

        btnRename.isVisible = state.isOwner && !state.isMutating
        // The whole invite card is the owner's: a guardian gets no code to
        // copy or share, and no Regenerate.
        inviteCard.isVisible = state.isOwner
        btnRegen.isVisible = state.isOwner && !state.isMutating
        // The owner deletes; everyone else leaves. Before the Circle has
        // been read, neither is offered.
        btnLeave.isVisible = circle != null && !state.isOwner
        btnDelete.isVisible = circle != null && state.isOwner
        // The owner cannot leave or hand the Circle over: it is built on
        // their band (docs/circles.md §16). The line under Delete says why.
        tvDeleteNote.isVisible = btnDelete.isVisible
        btnLeave.isEnabled = !state.isMutating
        btnDelete.isEnabled = !state.isMutating

        val code = circle?.inviteCode.orEmpty()
        // XXXX-XXXX, as on the invite step and in the share message.
        tvCode.text = InviteCode.display(code)
        btnCopy.isEnabled = code.isNotEmpty()
        btnShare.isEnabled = code.isNotEmpty()

        tvCodeExpiry.text = when {
            circle == null || circle.inviteExpiresAt <= 0L -> ""
            state.isInviteExpired -> getString(R.string.label_circle_invite_expired)
            else -> {
                val hours = ((circle.inviteExpiresAt - state.nowMillis) / 3_600_000L).toInt()
                if (hours >= 1) getString(R.string.label_circle_invite_expires_in, hours)
                else getString(R.string.label_circle_invite_expires_soon)
            }
        }

        renderDeleteDialog(state)

        tvMembersHeader.text = getString(R.string.label_circle_members_header, state.members.size)
        memberAdapter.submitMembers(
            members = state.members,
            selectedUid = null,
            isAdmin = state.isOwner
        )
    }

    private fun handleEvent(event: CircleManagementEvent) {
        when (event) {
            is CircleManagementEvent.ShowMessage ->
                Toast.makeText(this, event.text, Toast.LENGTH_SHORT).show()
            CircleManagementEvent.Close -> finish()
        }
    }

    private fun copyCode() {
        if (!viewModel.uiState.value.isOwner) return
        val code = viewModel.uiState.value.circle?.inviteCode.orEmpty()
        if (code.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        // Copied as shown; the join field takes it with or without the hyphen.
        clipboard.setPrimaryClip(ClipData.newPlainText("Circle Invite Code", InviteCode.display(code)))
        Toast.makeText(this, R.string.toast_code_copied, Toast.LENGTH_SHORT).show()
    }

    private fun shareCode() {
        if (!viewModel.uiState.value.isOwner) return
        val circle = viewModel.uiState.value.circle ?: return
        if (circle.inviteCode.isBlank()) return
        val text = InviteShareText.forCode(circle.inviteCode)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.btn_circle_share_code)))
    }

    private fun showRenameDialog() {
        val content = LayoutInflater.from(this).inflate(R.layout.dialog_create_circle, null)
        val etName = content.findViewById<TextInputEditText>(R.id.et_circle_name)
        etName.setText(viewModel.uiState.value.circle?.name.orEmpty())

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.title_rename_circle)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_save) { _, _ ->
                viewModel.onRenameCircle(etName.text?.toString().orEmpty())
            }
            .show()
    }

    private fun confirmRemoveMember(member: CircleMemberUi) {
        val name = member.displayName.ifBlank { getString(R.string.label_track_wearer_unknown) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_circle_remove_title)
            .setMessage(getString(R.string.dialog_circle_remove_message, name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_circle_remove) { _, _ ->
                viewModel.onRemoveMember(member.uid)
            }
            .show()
    }

    private fun confirmLeaveCircle() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_circle_leave_title)
            .setMessage(R.string.dialog_circle_leave_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.btn_circle_leave) { _, _ ->
                viewModel.onLeaveCircle()
            }
            .show()
    }

    /**
     * The two delete confirmations, drawn from [CircleManagementUiState.deleteStep]
     * (the ViewModel holds the flow, so it is tested there): the warning that
     * members lose access, with Continue; then the last one, which names the
     * Circle, says it cannot be undone and has the red Delete. Each dialog
     * reports its own close, which the ViewModel ignores once a button has
     * moved the flow on.
     */
    private fun renderDeleteDialog(state: CircleManagementUiState) {
        val step = state.deleteStep
        if (step == deleteDialogStep) return
        closeDeleteDialog()
        deleteDialogStep = step
        deleteDialog = when (step) {
            DeleteStep.NONE -> null
            DeleteStep.WARNING -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_circle_delete_title)
                .setMessage(R.string.dialog_circle_delete_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.btn_circle_delete_continue) { _, _ ->
                    viewModel.onDeleteWarningAccepted()
                }
                .setOnDismissListener { viewModel.onDeleteDialogDismissed(DeleteStep.WARNING) }
                .show()
            DeleteStep.FINAL -> {
                val name = state.circle?.name?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.title_circle_management)
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.dialog_circle_delete_final_title, name))
                    .setMessage(R.string.dialog_circle_delete_final_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.btn_circle_delete_final) { _, _ ->
                        viewModel.onDeleteConfirmed()
                    }
                    .setOnDismissListener { viewModel.onDeleteDialogDismissed(DeleteStep.FINAL) }
                    .show()
                    .also {
                        // Destructive. DESIGN: Jul (a placeholder red on the theme's text button).
                        it.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(getColor(R.color.error_red))
                    }
            }
        }
    }

    /** Closes the open delete dialog without reporting it as a Cancel. */
    private fun closeDeleteDialog() {
        deleteDialog?.let {
            it.setOnDismissListener(null)
            it.dismiss()
        }
        deleteDialog = null
    }

    override fun onDestroy() {
        // A recreated screen reopens the same step from the state; this one
        // must not leak its window or count as a Cancel.
        closeDeleteDialog()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_CIRCLE_ID = "com.example.guardband.extra.CIRCLE_ID"

        fun intent(context: Context, circleId: String): Intent =
            Intent(context, CircleManagementActivity::class.java)
                .putExtra(EXTRA_CIRCLE_ID, circleId)
    }
}
