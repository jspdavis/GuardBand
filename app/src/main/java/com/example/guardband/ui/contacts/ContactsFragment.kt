package com.example.guardband.ui.contacts

import android.content.ActivityNotFoundException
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.example.guardband.R
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.SafetyContactRules
import com.example.guardband.ui.home.HomeViewModel
import com.google.android.material.button.MaterialButton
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
 * View ids: ib_contacts_settings, ib_contacts_notifications,
 * tv_contacts_title, tv_contacts_count, tv_contacts_no_band,
 * progress_contacts, ll_contacts_empty, tv_contacts_empty, rv_contacts,
 * btn_contacts_pick, btn_contacts_type, tv_contacts_add_blocked.
 */
class ContactsFragment : Fragment(R.layout.fragment_contacts) {

    private lateinit var tvCount: TextView
    private lateinit var tvNoBand: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var llEmpty: LinearLayout
    private lateinit var btnPick: MaterialButton
    private lateinit var btnType: MaterialButton
    private lateinit var tvAddBlocked: TextView
    private lateinit var adapter: ContactAdapter

    /**
     * Host-scoped since 2026-10-27, like [AlertViewModel][com.example.guardband.ui.alert.AlertViewModel]:
     * the Device tab reads the same instance for its contacts count, so there
     * is still one contacts listener. It ends with the host (Log Out).
     */
    private val viewModel: ContactsViewModel by activityViewModels { ContactsViewModel.Factory }
    private val homeViewModel: HomeViewModel by activityViewModels { HomeViewModel.Factory }

    /** Registered before the view exists, as the Activity Result API requires. */
    private val pickContact: ActivityResultLauncher<Unit> =
        registerForActivityResult(PhoneContactPicker.Contract()) { uri -> onPicked(uri) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<ImageButton>(R.id.ib_contacts_settings)
            .setOnClickListener { homeViewModel.onSettingsClicked() }
        view.findViewById<ImageButton>(R.id.ib_contacts_notifications)
            .setOnClickListener { homeViewModel.onNotificationsClicked() }

        tvCount      = view.findViewById(R.id.tv_contacts_count)
        tvNoBand     = view.findViewById(R.id.tv_contacts_no_band)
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
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private fun render(state: ContactsUiState) {
        progressBar.isVisible = state.isLoading || state.isMutating

        tvCount.isVisible = !state.isLoading
        tvCount.text = getString(R.string.label_contacts_count, state.count, SafetyContactRules.MAX_CONTACTS)

        tvNoBand.isVisible = state.showNoBand
        llEmpty.isVisible = state.showEmpty

        btnPick.isEnabled = state.canAdd
        btnType.isEnabled = state.canAdd
        val block = state.addBlock
        tvAddBlocked.isVisible = block != null && !state.isLoading
        tvAddBlocked.text = block?.let { ContactAdapter.wordingOf(resources, it) }

        adapter.submitList(state.rows)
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
        ContactDialogs.showEditor(requireContext(), contact) { name, phone ->
            viewModel.onEditorSubmitted(contactId = contact?.id.orEmpty(), name = name, phone = phone)
        }
    }

    private fun confirmDelete(contact: EmergencyContact) {
        ContactDialogs.confirmDelete(requireContext(), contact) {
            viewModel.onDeleteConfirmed(contact.id)
        }
    }
}
