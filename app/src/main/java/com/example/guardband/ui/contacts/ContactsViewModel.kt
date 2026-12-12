package com.example.guardband.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandRepository
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.data.repository.ContactRepository
import com.example.guardband.data.repository.PhoneRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Safety tab (2026-12-09): the up to three people the band texts when its
 * wearer presses the panic button (FR-05, FR-06).
 *
 * The list comes from [ContactRepository.observeContacts] and is never edited
 * locally. A change only sends the call; the new list arrives through the
 * flow, so what is on screen is always what is stored. Each change stores
 * the private list and the band's copy in one write (the repository's job).
 *
 * The cap, the number rule and duplicates are checked here first, only so
 * the screen can refuse early with a useful message ([ContactInput]); the
 * repository checks again and its verdict wins.
 *
 * A contact is added from the phone's contacts (the system picker, no
 * permission) or typed in; either way it goes through the same editor, which
 * shows the number as it will be stored. Guardians picked from the Circle
 * are saved as they are, several at once ([onCircleMembersPicked]).
 *
 * Host-scoped (the Device tab reads its count, Track its emptiness), so there
 * is one contacts listener, one band listener and one listener on the
 * account's own number (a contact may not be it, 2026-12-10).
 */
class ContactsViewModel(
    private val contactRepository: ContactRepository,
    private val bandRepository: BandRepository,
    private val phoneRepository: PhoneRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ContactsUiState(isLoading = true))
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    private val _events = Channel<ContactsEvent>(Channel.BUFFERED)
    val events: Flow<ContactsEvent> = _events.receiveAsFlow()

    init {
        observeContacts()
        observeBand()
        observeOwnPhone()
    }

    // ── Adding ────────────────────────────────────────────────────────────────

    /** "Type a number": the editor, empty. Refused, with the reason, when there is no room. */
    fun onTypeClicked() {
        if (refuseAdd()) return
        _events.trySend(ContactsEvent.ShowContactEditor(null))
    }

    /** "Pick from contacts": the system picker. Refused, with the reason, when there is no room. */
    fun onPickClicked() {
        if (refuseAdd()) return
        _events.trySend(ContactsEvent.LaunchContactPicker)
    }

    /**
     * The picker's answer: the contact's display name and the one number the
     * user tapped, or nulls when they backed out. Only these two are kept,
     * never the contact's URI or id. The editor opens on them, with the
     * number in its stored form when it is a Philippine mobile, so the user
     * sees it and can change either before saving.
     */
    fun onContactPicked(name: String?, phone: String?) {
        if (phone.isNullOrBlank()) {
            if (name != null) _events.trySend(ContactsEvent.ShowMessage(MSG_PICKED_NO_NUMBER))
            return
        }
        _events.trySend(
            ContactsEvent.ShowContactEditor(
                EmergencyContact(name = name.orEmpty().trim(), phone = ContactInput.prefillPhone(phone))
            )
        )
    }

    /** No app on the phone answers the picker. The wording lives here with every other message. */
    fun onPickerUnavailable() {
        _events.trySend(ContactsEvent.ShowMessage(MSG_NO_PICKER))
    }

    /** A contact was picked but its row could not be read. */
    fun onPickFailed() {
        _events.trySend(ContactsEvent.ShowMessage(MSG_PICK_FAILED))
    }

    /** True, after telling the user why, when a contact cannot be added now. */
    private fun refuseAdd(): Boolean {
        val state = _uiState.value
        if (state.isLoading || state.isMutating) return true
        if (state.addBlock != null) {
            _events.trySend(ContactsEvent.ShowMessage(MSG_CONTACTS_FULL))
            return true
        }
        return false
    }

    // ── Editing ───────────────────────────────────────────────────────────────

    /** A tap on a row: the editor on that contact. Always allowed, over the cap too. */
    fun onEditClicked(contact: EmergencyContact) {
        _events.trySend(ContactsEvent.ShowContactEditor(contact))
    }

    /**
     * Saves what the editor collected. [contactId] is blank for a new contact
     * and the stored id for an edit. The phone goes to the repository as
     * typed; it is the only layer that decides the stored form.
     */
    fun onEditorSubmitted(contactId: String, name: String, phone: String) {
        val state = _uiState.value
        if (state.isMutating) return

        ContactInput.problemWith(name, phone, state.contacts, editingId = contactId, ownPhone = state.ownPhone)?.let {
            _events.trySend(ContactsEvent.ShowMessage(it))
            return
        }

        val contact = EmergencyContact(id = contactId, name = name, phone = phone)
        val isNew = contactId.isBlank()

        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            val result = if (isNew) {
                contactRepository.addContact(contact).map { }
            } else {
                contactRepository.updateContact(contact)
            }
            _uiState.update { it.copy(isMutating = false) }
            result
                .onSuccess {
                    _events.send(ContactsEvent.ShowMessage(if (isNew) MSG_CONTACT_ADDED else MSG_CONTACT_SAVED))
                }
                .onFailure { _events.send(ContactsEvent.ShowMessage(messageFor(it))) }
        }
    }

    /**
     * "Add from your Circle"'s Add (Stitch, 2026-12-12): each picked
     * guardian's name and number saved as a contact, in order, with no
     * editor in between (the user can edit one afterwards). Each is checked
     * first against the list as it stands plus those just added, like the
     * editor's save; the first refusal or failure stops the rest and says
     * why, and what was already saved stays.
     */
    fun onCircleMembersPicked(picks: List<CircleCandidate>) {
        val state = _uiState.value
        if (picks.isEmpty() || state.isLoading || state.isMutating) return

        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            val current = state.contacts.toMutableList()
            var added = 0
            var problem: String? = null
            for (pick in picks) {
                ContactInput.problemWith(pick.name, pick.phone, current, ownPhone = state.ownPhone)?.let {
                    problem = it
                }
                if (problem != null) break
                val result = contactRepository.addContact(EmergencyContact(name = pick.name, phone = pick.phone))
                result.onSuccess {
                    current += it
                    added++
                }.onFailure { problem = messageFor(it) }
                if (problem != null) break
            }
            _uiState.update { it.copy(isMutating = false) }
            if (added > 0) {
                _events.send(ContactsEvent.ShowMessage(if (added == 1) MSG_CONTACT_ADDED else msgContactsAdded(added)))
            }
            problem?.let { _events.send(ContactsEvent.ShowMessage(it)) }
        }
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    /** Called after the user confirms the delete dialog. */
    fun onDeleteConfirmed(contactId: String) {
        if (_uiState.value.isMutating) return

        _uiState.update { it.copy(isMutating = true) }
        viewModelScope.launch {
            contactRepository.deleteContact(contactId)
                .also { _uiState.update { state -> state.copy(isMutating = false) } }
                .onSuccess { _events.send(ContactsEvent.ShowMessage(MSG_CONTACT_DELETED)) }
                .onFailure { _events.send(ContactsEvent.ShowMessage(messageFor(it))) }
        }
    }

    // ── Reads ─────────────────────────────────────────────────────────────────

    /**
     * Collects for the ViewModel's whole life, so an edit made on another
     * device shows up without the user leaving the tab.
     *
     * A failure leaves the last good list on screen rather than blanking it:
     * stale contacts are more use in an emergency than none.
     */
    private fun observeContacts() {
        viewModelScope.launch {
            contactRepository.observeContacts().collect { result ->
                result
                    .onSuccess { contacts ->
                        _uiState.update {
                            it.copy(isLoading = false, contacts = contacts, loadFailed = false)
                        }
                    }
                    .onFailure { error ->
                        _uiState.update { it.copy(isLoading = false, loadFailed = true) }
                        _events.send(ContactsEvent.ShowMessage(messageFor(error)))
                    }
            }
        }
    }

    /** Whether the account wears a band, for "Not on a band yet". */
    private fun observeBand() {
        viewModelScope.launch {
            bandRepository.observeBands()
                .map { BandSelection.ownBandOf(it) != null }
                .distinctUntilChanged()
                .collect { wears -> _uiState.update { it.copy(wearsBand = wears) } }
        }
    }

    /**
     * The account's own number, so the editor can refuse it early. A failed
     * read keeps the last one: the repository checks again on every write.
     */
    private fun observeOwnPhone() {
        viewModelScope.launch {
            phoneRepository.observeOwnPhone().collect { result ->
                result.onSuccess { phone -> _uiState.update { it.copy(ownPhone = phone) } }
            }
        }
    }

    // ── Errors ────────────────────────────────────────────────────────────────

    /** Wording for a failure, shared with onboarding ([ContactInput]). */
    private fun messageFor(error: Throwable): String =
        ContactInput.messageFor(error, hasFlaggedContact = _uiState.value.hasFlagged)

    companion object {
        const val MSG_CONTACT_ADDED = "Contact added."

        /** Several added at once from the Circle (never 1: that is [MSG_CONTACT_ADDED]). */
        fun msgContactsAdded(count: Int): String = "$count contacts added."
        const val MSG_CONTACT_SAVED = "Contact updated."
        const val MSG_CONTACT_DELETED = "Contact deleted."

        const val MSG_NAME_INVALID = "Enter the contact's name."
        const val MSG_NAME_TOO_LONG = "That name is too long. Keep it under 100 characters."
        const val MSG_PHONE_INVALID = "Enter a Philippine mobile number, like 09171234567."
        const val MSG_CONTACTS_FULL = "You can have up to 3 contacts. Remove one to add another."
        const val MSG_DUPLICATE = "That number is already one of your contacts."

        // DESIGN: Jul (wording)
        const val MSG_SELF_PHONE = "That's your own number. Add someone who can come and help."

        const val MSG_PICKED_NO_NUMBER = "That contact has no phone number."
        const val MSG_NO_PICKER = "No app on this phone can pick a contact. Type the number instead."
        const val MSG_PICK_FAILED = "Could not read that contact. Type the number instead."

        const val MSG_CONTACT_GONE = "That contact no longer exists."
        const val MSG_NO_CONNECTION = "No connection. Check your network and try again."
        const val MSG_UNCONFIRMED = "Could not confirm the change. It may still save when you reconnect."
        const val MSG_LIST_REFUSED = "This list could not be saved. Remove or edit the contact that is flagged."
        const val MSG_REFUSED = "You don't have permission to change these contacts."
        const val MSG_SESSION_EXPIRED = "You are no longer signed in. Please sign in again."
        const val MSG_GENERIC_FAILURE = "Something went wrong. Try again."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ContactsViewModel(
                    RepositoryProvider.contactRepository,
                    RepositoryProvider.bandRepository,
                    RepositoryProvider.phoneRepository
                )
            }
        }
    }
}
