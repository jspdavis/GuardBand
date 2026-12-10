package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy
import com.example.guardband.data.repository.SafetyContactRules

/**
 * One row of the Safety tab: a stored contact, and why the band does not text
 * it ([notTexted], null when it does).
 */
data class ContactRow(
    val contact: EmergencyContact,
    val notTexted: BandContactsCopy.NotTexted? = null
) {
    companion object {
        /** Every stored contact, with its reason when the band does not text it. */
        fun rowsOf(contacts: List<EmergencyContact>): List<ContactRow> {
            val notTexted = BandContactsCopy.select(contacts).notTexted
            return contacts.map { ContactRow(it, notTexted[it.id]) }
        }
    }
}

/**
 * Why the add buttons are off (2026-12-09). The cap counts **stored**
 * contacts, texted or not, so each case says what to remove.
 */
sealed interface AddBlock {
    /** Three stored, all texted. */
    object Full : AddBlock

    /** Three stored, and at least one of them is not texted: it still counts. */
    object FullWithUntexted : AddBlock

    /** More than three stored from before the cap; [toRemove] must go before one can be added. */
    data class OverCap(val toRemove: Int) : AddBlock

    companion object {
        /**
         * Null while a contact may be added to [contacts]; otherwise why not.
         * Shared by the Safety tab and onboarding's contacts step.
         */
        fun of(contacts: List<EmergencyContact>): AddBlock? {
            val count = contacts.size
            return when {
                SafetyContactRules.canAdd(count) -> null
                count > SafetyContactRules.MAX_CONTACTS ->
                    OverCap(toRemove = count - SafetyContactRules.MAX_CONTACTS + 1)
                BandContactsCopy.select(contacts).notTexted.isNotEmpty() -> FullWithUntexted
                else -> Full
            }
        }
    }
}

/** Render state for [ContactsFragment]. */
data class ContactsUiState(
    /** True until the first read of the contact list completes. */
    val isLoading: Boolean = false,

    /**
     * True while an add, edit or delete is in flight. Separate from
     * [isLoading] so a mutation does not make the list look like it is
     * reloading, and so the double-submit guard does not also block on a
     * slow first read.
     */
    val isMutating: Boolean = false,

    /** The stored list, in the order the contacts were added. */
    val contacts: List<EmergencyContact> = emptyList(),

    /**
     * True when the last read failed. [contacts] then still holds the last
     * good list, which is deliberate: stale contacts are more use in an
     * emergency than none.
     */
    val loadFailed: Boolean = false,

    /**
     * Whether the account wears a band, so the contacts reach one; null until
     * the bands have been read. False shows "Not on a band yet".
     */
    val wearsBand: Boolean? = null,

    /** The account's own number (stored form), null when it has none: never a contact. */
    val ownPhone: String? = null
) {
    /** Every stored contact, with its reason when the band does not text it. */
    val rows: List<ContactRow> get() = ContactRow.rowsOf(contacts)

    /** How many are stored: the header's "n of 3", the Device tab's count, Track's prompt. */
    val count: Int get() = contacts.size

    /** Whether any stored contact is not on the band. */
    val hasFlagged: Boolean get() = ContactInput.hasFlagged(contacts)

    /** Null while a contact may be added; otherwise why the add buttons are off. */
    val addBlock: AddBlock? get() = AddBlock.of(contacts)

    /** The add buttons are live: the list has loaded, nothing is in flight, and there is room. */
    val canAdd: Boolean get() = !isLoading && !isMutating && addBlock == null

    /**
     * The empty state: loaded, and nothing stored. Not after a failed read,
     * where the last good list (or nothing) stays on screen instead.
     */
    val showEmpty: Boolean get() = !isLoading && !loadFailed && contacts.isEmpty()

    /** "Not on a band yet": the account wears no band, so the list reaches nobody yet. */
    val showNoBand: Boolean get() = wearsBand == false
}
