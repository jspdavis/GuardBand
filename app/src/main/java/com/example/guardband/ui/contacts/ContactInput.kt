package com.example.guardband.ui.contacts

import com.example.guardband.data.repository.ContactError
import com.example.guardband.utils.InputValidator

/**
 * What the contact editor's fields may hold, and how a failed contact write
 * is worded: shared by [ContactsViewModel] (the Safety tab) and onboarding's
 * emergency contacts step, so the two can never accept or word things
 * differently. Pure; the messages are [ContactsViewModel]'s `MSG_*`.
 *
 * The checks are [InputValidator]'s. The repository still normalises the
 * phone and has the last word ([ContactError.Validation]).
 */
object ContactInput {

    /** Why the typed fields cannot be saved, or null when they can. */
    fun problemWith(name: String, phone: String, relationship: String): String? = when {
        !InputValidator.isValidContactName(name) -> ContactsViewModel.MSG_NAME_INVALID
        !InputValidator.isValidPhone(phone) -> ContactsViewModel.MSG_PHONE_INVALID
        !InputValidator.isValidContactRelationship(relationship) -> ContactsViewModel.MSG_RELATIONSHIP_INVALID
        else -> null
    }

    /** Wording for a [ContactError]. Never shows the exception text. */
    fun messageFor(error: Throwable): String = when (error) {
        ContactError.MaximumContacts -> ContactsViewModel.MSG_CONTACTS_FULL
        ContactError.Duplicate -> ContactsViewModel.MSG_DUPLICATE
        ContactError.Validation -> ContactsViewModel.MSG_PHONE_INVALID
        ContactError.NotFound -> ContactsViewModel.MSG_CONTACT_GONE
        ContactError.Network -> ContactsViewModel.MSG_NO_CONNECTION
        ContactError.PermissionDenied -> ContactsViewModel.MSG_REFUSED
        ContactError.NotSignedIn -> ContactsViewModel.MSG_SESSION_EXPIRED
        else -> ContactsViewModel.MSG_GENERIC_FAILURE
    }
}
