package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact

/**
 * Every contact write, as one pure step (2026-12-09): the list a change
 * leaves, and the multi-path update that stores it.
 *
 * **Both copies are rewritten whole, in one update.** The private copy is
 * `users/{uid}/emergency_contacts`, the band's is `devices/{band}/contacts`
 * ([BandContactsCopy]). One `updateChildren` either lands both or neither, so
 * they cannot drift apart, and a failed write leaves the screen on the stored
 * list. Two phones editing at the same moment end with the last write's list
 * (a documented limitation: docs/database-rules.md §12), never with a fourth
 * contact on the band.
 *
 * The rewrite stores only `name` and `phone`: a contact's old `relationship`
 * and `emergency` values are dropped by the first rewrite (2026-12-09).
 * Contacts kept from before the Safety tab's rules (a number from abroad, a
 * fourth contact) are rewritten exactly as stored, never deleted.
 *
 * Used by [FirebaseContactRepository], by [FirebaseBandRepository] when a
 * band is paired, and by [InMemoryContactRepository], so all three pick the
 * band's contacts with the one [BandContactsCopy.select].
 */
object ContactWritePlan {

    const val NODE_USERS = "users"
    const val NODE_DEVICES = "devices"

    /** A change to the stored list. */
    sealed class Change {
        /** Adds [contact] under [newId], a key the caller has just made. */
        data class Add(val contact: EmergencyContact, val newId: String) : Change()

        /** Replaces the name and number of the contact with [EmergencyContact.id]. */
        data class Update(val contact: EmergencyContact) : Change()

        data class Delete(val contactId: String) : Change()
    }

    /**
     * The list [change] leaves of [current], or the [ContactError] that
     * refuses it: [ContactError.MaximumContacts] for an add at the cap,
     * [ContactError.Duplicate], [ContactError.Validation] for a name or number
     * [SafetyContactRules] refuses, [ContactError.SelfPhone] for the
     * account's own number ([ownPhone], stored form, null when it has none),
     * [ContactError.NotFound] for an edit or delete of a contact that is gone.
     */
    fun apply(
        current: List<EmergencyContact>,
        change: Change,
        ownPhone: String? = null
    ): Result<List<EmergencyContact>> =
        when (change) {
            is Change.Add -> checked(change.contact, current, editingId = "", ownPhone).map { (name, phone) ->
                current + EmergencyContact(id = change.newId, name = name, phone = phone)
            }

            is Change.Update -> when {
                change.contact.id.isBlank() || current.none { it.id == change.contact.id } ->
                    Result.failure(ContactError.NotFound)

                else -> checked(change.contact, current, editingId = change.contact.id, ownPhone).map { (name, phone) ->
                    current.map {
                        if (it.id == change.contact.id) EmergencyContact(id = it.id, name = name, phone = phone) else it
                    }
                }
            }

            is Change.Delete ->
                if (change.contactId.isBlank() || current.none { it.id == change.contactId }) {
                    Result.failure(ContactError.NotFound)
                } else {
                    Result.success(current.filterNot { it.id == change.contactId })
                }
        }

    /**
     * The multi-path update that stores [contacts] for [uid]: the private copy,
     * and the band's when the account wears [band] (none for an account with
     * no band). [profileName] is the account's stored name, of which only the
     * first word reaches the band; [updatedAt] is the server timestamp.
     */
    fun paths(
        uid: String,
        band: String?,
        contacts: List<EmergencyContact>,
        profileName: String?,
        updatedAt: Any
    ): Map<String, Any?> = buildMap {
        put("$NODE_USERS/$uid/${ContactFields.NODE_EMERGENCY_CONTACTS}", privateCopy(contacts))
        if (band != null) put(bandPath(band), bandCopy(contacts, profileName, updatedAt))
    }

    /**
     * The paths a pairing adds to its own update: the new band's copy, and,
     * when the account moves from another band it owns, that band's copy
     * removed. The same selection as every contact write.
     */
    fun pairingPaths(
        newBand: String,
        oldBand: String?,
        contacts: List<EmergencyContact>,
        profileName: String?,
        updatedAt: Any
    ): Map<String, Any?> = buildMap {
        put(bandPath(newBand), bandCopy(contacts, profileName, updatedAt))
        if (oldBand != null && oldBand != newBand) put(bandPath(oldBand), null)
    }

    /** Where [band]'s copy lives. Also what Delete account removes. */
    fun bandPath(band: String): String = "$NODE_DEVICES/$band/${BandContactsCopy.NODE_CONTACTS}"

    /** The whole `devices/{band}/contacts` node for [contacts]. */
    fun bandCopy(contacts: List<EmergencyContact>, profileName: String?, updatedAt: Any): Map<String, Any> =
        BandContactsCopy.toWire(
            BandContactsCopy.select(contacts),
            BandContactsCopy.wearerFirstName(profileName),
            updatedAt
        )

    /** The private node, keyed by id; null (removed) when there are none. */
    private fun privateCopy(contacts: List<EmergencyContact>): Map<String, Any>? =
        contacts.associate { contact ->
            contact.id to mapOf(
                ContactFields.FIELD_NAME to contact.name,
                ContactFields.FIELD_PHONE to contact.phone
            )
        }.ifEmpty { null }

    private fun checked(
        contact: EmergencyContact,
        current: List<EmergencyContact>,
        editingId: String,
        ownPhone: String?
    ): Result<Pair<String, String>> =
        when (val check = SafetyContactRules.check(contact.name, contact.phone, current, editingId, ownPhone)) {
            is SafetyContactRules.Check.Ok -> Result.success(check.name to check.phone)
            is SafetyContactRules.Check.Refused -> Result.failure(
                when (check.problem) {
                    SafetyContactRules.Problem.FULL -> ContactError.MaximumContacts
                    SafetyContactRules.Problem.DUPLICATE -> ContactError.Duplicate
                    SafetyContactRules.Problem.OWN_NUMBER -> ContactError.SelfPhone
                    SafetyContactRules.Problem.NAME_MISSING,
                    SafetyContactRules.Problem.NAME_TOO_LONG,
                    SafetyContactRules.Problem.PHONE_INVALID -> ContactError.Validation
                }
            )
        }
}
