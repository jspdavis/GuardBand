package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import kotlinx.coroutines.flow.Flow

/**
 * Emergency contacts for the signed-in user (FR-06): the people the band
 * texts when its wearer presses the panic button.
 *
 * Failures are returned as [Result.failure] carrying a [ContactError], which
 * has no message: each screen words its own errors. Suspend functions may be
 * called from the main thread (e.g. viewModelScope).
 *
 * **Every add, edit and delete stores two copies in one write** (2026-12-09,
 * [ContactWritePlan]): `users/{uid}/emergency_contacts`, and the band's copy
 * at `devices/{band}/contacts` when the account wears a band. The rules for a
 * contact are [SafetyContactRules]': at most
 * [MAX_CONTACTS][SafetyContactRules.MAX_CONTACTS] stored, PH mobile numbers
 * only, no duplicates. Security Rules cannot count children, so the cap on
 * the private copy is enforced here; the band's copy is capped by its rules
 * too (fixed keys 0 to 2).
 */
interface ContactRepository {

    /**
     * The user's contacts, re-emitted on every change.
     *
     * Emits once the first read completes and again whenever the data changes.
     * A failed read is emitted as [Result.failure] rather than swallowed into
     * an empty list, so the screen can tell "no contacts" from "could not
     * load". Same shape as [AlertRepository]'s flows.
     */
    fun observeContacts(): Flow<Result<List<EmergencyContact>>>

    /**
     * Stores [contact] under a new key and returns it with that key in
     * [EmergencyContact.id].
     *
     * The phone is normalised to `+639XXXXXXXXX` before it is written
     * ([SafetyContactRules.normalizePhone]); a number it refuses, or a blank
     * name, fails with [ContactError.Validation]. Fails with
     * [ContactError.MaximumContacts] when three or more are stored, and with
     * [ContactError.Duplicate] for a number already stored. Only the name and
     * the number are stored; [EmergencyContact.relationship] is ignored.
     */
    suspend fun addContact(contact: EmergencyContact): Result<EmergencyContact>

    /**
     * Replaces the name and number of [EmergencyContact.id] with [contact]'s.
     *
     * Validated and normalised exactly like [addContact], except that the
     * count never refuses an edit. Fails with [ContactError.NotFound] if the
     * contact is gone.
     */
    suspend fun updateContact(contact: EmergencyContact): Result<Unit>

    /**
     * Removes the contact with [contactId].
     *
     * Fails with [ContactError.NotFound] when there is no such contact. The
     * last contact may be deleted: the list can be empty.
     */
    suspend fun deleteContact(contactId: String): Result<Unit>

    /**
     * Sets the emergency designation flag on the contact with [contactId] to [emergency].
     *
     * Lightweight single-field update — not subject to min/max bounds.
     * Fails with [ContactError.NotFound] when the contact is gone.
     */
    suspend fun toggleEmergency(contactId: String, emergency: Boolean): Result<Unit>
}
