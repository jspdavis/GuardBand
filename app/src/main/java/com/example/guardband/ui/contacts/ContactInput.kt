package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy
import com.example.guardband.data.repository.ContactError
import com.example.guardband.data.repository.SafetyContactRules

/**
 * What a contact may be, and how a contact problem is worded: shared by
 * [ContactsViewModel] (the Safety tab) and onboarding's emergency contacts
 * step, so the two can never accept or word things differently. Pure; the
 * messages are [ContactsViewModel]'s `MSG_*`.
 *
 * The rules are [SafetyContactRules]' (2026-12-09): a name, a Philippine
 * mobile number, no duplicate, at most three stored. The repository checks
 * them again and has the last word.
 */
object ContactInput {

    /**
     * Why the typed fields cannot be saved against [contacts], or null when
     * they can. [editingId] is blank for a new contact; [ownPhone] is the
     * account's own number, null when it has none.
     */
    fun problemWith(
        name: String,
        phone: String,
        contacts: List<EmergencyContact>,
        editingId: String = "",
        ownPhone: String? = null
    ): String? = when (val check = SafetyContactRules.check(name, phone, contacts, editingId, ownPhone)) {
        is SafetyContactRules.Check.Ok -> null
        is SafetyContactRules.Check.Refused -> when (check.problem) {
            SafetyContactRules.Problem.FULL -> ContactsViewModel.MSG_CONTACTS_FULL
            SafetyContactRules.Problem.NAME_MISSING -> ContactsViewModel.MSG_NAME_INVALID
            SafetyContactRules.Problem.NAME_TOO_LONG -> ContactsViewModel.MSG_NAME_TOO_LONG
            SafetyContactRules.Problem.PHONE_INVALID -> ContactsViewModel.MSG_PHONE_INVALID
            SafetyContactRules.Problem.DUPLICATE -> ContactsViewModel.MSG_DUPLICATE
            SafetyContactRules.Problem.OWN_NUMBER -> ContactsViewModel.MSG_SELF_PHONE
        }
    }

    /**
     * What a typed or picked number will be stored as, or null when it is not
     * one the band may text. The editor shows it under the field, so the user
     * sees the stored form before saving.
     */
    fun storedFormOf(phone: String): String? = SafetyContactRules.normalizePhone(phone)

    /**
     * A picked number in the form the editor should start with: the stored
     * form when it is a Philippine mobile, otherwise as the phone's contacts
     * app had it, so the user can see what is wrong and fix it.
     */
    fun prefillPhone(picked: String): String = storedFormOf(picked) ?: picked.trim()

    /**
     * Wording for a failed contact write. Never shows the exception text.
     *
     * [hasFlaggedContact] is whether the list holds a contact the band does
     * not text ([BandContactsCopy.NotTexted]). A refusal by the Security Rules
     * then most likely comes from that row (an older stored number the rules
     * no longer accept fails the whole rewrite), so the message points at it
     * rather than at a permission.
     */
    fun messageFor(error: Throwable, hasFlaggedContact: Boolean = false): String = when (error) {
        ContactError.MaximumContacts -> ContactsViewModel.MSG_CONTACTS_FULL
        ContactError.Duplicate -> ContactsViewModel.MSG_DUPLICATE
        ContactError.SelfPhone -> ContactsViewModel.MSG_SELF_PHONE
        ContactError.Validation -> ContactsViewModel.MSG_PHONE_INVALID
        ContactError.NotFound -> ContactsViewModel.MSG_CONTACT_GONE
        ContactError.Network -> ContactsViewModel.MSG_NO_CONNECTION
        ContactError.Unconfirmed -> ContactsViewModel.MSG_UNCONFIRMED
        ContactError.PermissionDenied ->
            if (hasFlaggedContact) ContactsViewModel.MSG_LIST_REFUSED else ContactsViewModel.MSG_REFUSED
        ContactError.NotSignedIn -> ContactsViewModel.MSG_SESSION_EXPIRED
        else -> ContactsViewModel.MSG_GENERIC_FAILURE
    }

    /** True when any of [contacts] is not on the band, for [messageFor]. */
    fun hasFlagged(contacts: List<EmergencyContact>): Boolean =
        BandContactsCopy.select(contacts).notTexted.isNotEmpty()
}
