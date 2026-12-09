package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact

/** One-shot events emitted by [ContactsViewModel]. */
sealed interface ContactsEvent {
    data class ShowMessage(val text: String) : ContactsEvent

    /**
     * Open the add/edit dialog.
     *
     * [contact] is null for a blank new contact, a contact with no id for a
     * new one filled in from the phone's contacts, and a stored record for an
     * edit: one dialog for all three.
     */
    data class ShowContactEditor(val contact: EmergencyContact?) : ContactsEvent

    /**
     * Open the system contact picker ([PhoneContactPicker]): it returns only
     * the one number the user taps, so the app needs no contacts permission.
     */
    object LaunchContactPicker : ContactsEvent
}
