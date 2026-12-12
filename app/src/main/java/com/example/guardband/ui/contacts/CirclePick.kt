package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.SafetyContactRules

/**
 * One row of the "Add from your Circle" dialog (Stitch
 * safety_contacts_add_from_circle_dialog, 2026-12-12).
 *
 * @param added the guardian's number is already one of the contacts: the
 *   row is dimmed with an "Added" pill and cannot be picked.
 * @param checked picked for this add.
 * @param enabled can be tapped: not [added], and either [checked] (to
 *   unpick it) or there is room for one more.
 */
data class CirclePickRow(
    val candidate: CircleCandidate,
    val added: Boolean,
    val checked: Boolean,
    val enabled: Boolean
)

/**
 * The picker's rules, pure so they are tested: which guardians are already
 * contacts, and how many may be picked before the list is full
 * ([SafetyContactRules.MAX_CONTACTS]). The dialog keeps the picked uids;
 * [ContactsViewModel.onCircleMembersPicked] checks each one again.
 */
object CirclePick {

    /** How many more contacts fit. */
    fun room(contacts: List<EmergencyContact>): Int =
        (SafetyContactRules.MAX_CONTACTS - contacts.size).coerceAtLeast(0)

    /** True when [candidate]'s number is already a contact's, compared in stored form. */
    fun isAdded(candidate: CircleCandidate, contacts: List<EmergencyContact>): Boolean {
        val stored = SafetyContactRules.normalizePhone(candidate.phone) ?: candidate.phone
        return SafetyContactRules.isDuplicate(stored, contacts)
    }

    /** The rows for [candidates], in their order, with [picked] (uids) checked. */
    fun rows(
        candidates: List<CircleCandidate>,
        contacts: List<EmergencyContact>,
        picked: Set<String>
    ): List<CirclePickRow> {
        val room = room(contacts)
        val pickedCount = candidates.count { it.uid in picked && !isAdded(it, contacts) }
        return candidates.map { candidate ->
            val added = isAdded(candidate, contacts)
            val checked = !added && candidate.uid in picked
            CirclePickRow(
                candidate = candidate,
                added = added,
                checked = checked,
                enabled = !added && (checked || pickedCount < room)
            )
        }
    }

    /** The candidates [rows] has checked, in order: what Add sends. */
    fun picked(rows: List<CirclePickRow>): List<CircleCandidate> =
        rows.filter { it.checked }.map { it.candidate }

    /**
     * True when the picks have used the room left while some guardian could
     * still be picked: the dialog says why the rest are off.
     */
    fun isFull(rows: List<CirclePickRow>, contacts: List<EmergencyContact>): Boolean =
        rows.any { !it.added && !it.checked } && rows.count { it.checked } >= room(contacts)
}
