package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.utils.InputValidator
import com.google.firebase.database.DataSnapshot

/**
 * The on-disk shape of one `users/{uid}/emergency_contacts/{id}` record, in one
 * place.
 *
 * The field names, and the read. Every write since 2026-12-09 goes through
 * [ContactWritePlan], which stores only `name` and `phone` and checks them
 * with [SafetyContactRules]; [validated] and [toFieldMap] remain for
 * [FirebaseUserProfileRepository.finalizeSignUp], the old sign-up's write,
 * which has no caller and goes with the password code.
 *
 * Nothing here logs. A contact's phone number is a third party's personal data.
 */
internal object ContactFields {

    const val NODE_EMERGENCY_CONTACTS = "emergency_contacts"

    const val FIELD_NAME = "name"
    const val FIELD_PHONE = "phone"
    const val FIELD_RELATIONSHIP = "relationship"
    /** The emergency-designation flag. Stored as a boolean; absent == false. */
    const val FIELD_EMERGENCY = "emergency"

    /**
     * [contact] trimmed and with its phone in E.164, ready to store.
     *
     * @param ownPhone The signed-in user's own phone (E.164), or null when not
     *   yet known (e.g. the account screen). If provided and the contact's
     *   normalized phone equals it, [ContactError.SelfPhone] is thrown: a
     *   guardian cannot be the same person as the dependent.
     * @throws ContactError.Validation if the name, phone or relationship fails
     *   [InputValidator]. Throwing rather than returning null because every
     *   caller is already inside a `Result`-producing wrapper.
     * @throws ContactError.SelfPhone if the contact's phone equals [ownPhone].
     */
    fun validated(contact: EmergencyContact, ownPhone: String? = null): EmergencyContact {
        if (!InputValidator.isValidContactName(contact.name)) throw ContactError.Validation
        if (!InputValidator.isValidContactRelationship(contact.relationship)) {
            throw ContactError.Validation
        }
        val phone = InputValidator.normalizePhoneToE164(contact.phone)
            ?: throw ContactError.Validation

        // REQ-PHONE-03/04: block a contact whose phone is the user's own.
        // Both sides are E.164 at this point, so a plain equality check is safe.
        if (ownPhone != null && phone == ownPhone) throw ContactError.SelfPhone

        return contact.copy(
            name = contact.name.trim(),
            phone = phone,
            relationship = contact.relationship.trim()
            // isEmergency is passed through unchanged — it is managed by toggleEmergency.
        )
    }

    /** The stored fields of an already-[validated] contact. */
    fun toFieldMap(contact: EmergencyContact): Map<String, Any> = mapOf(
        FIELD_NAME to contact.name,
        FIELD_PHONE to contact.phone,
        FIELD_RELATIONSHIP to contact.relationship,
        FIELD_EMERGENCY to contact.isEmergency
    )

    /**
     * Every contact under an `emergency_contacts` snapshot, in the order they
     * were added (push-id order, 2026-12-09): the order
     * [BandContactsCopy.select] picks the band's three from, so the rows that
     * are texted come first and the rows over the limit last. There is no
     * other ordering: every contact on the band is texted alike.
     */
    fun fromSnapshot(snapshot: DataSnapshot): List<EmergencyContact> =
        snapshot.children
            .mapNotNull { child ->
                val id = child.key ?: return@mapNotNull null
                EmergencyContact(
                    id = id,
                    name = child.child(FIELD_NAME).value?.toString().orEmpty(),
                    phone = child.child(FIELD_PHONE).value?.toString().orEmpty(),
                    relationship = child.child(FIELD_RELATIONSHIP).value?.toString().orEmpty(),
                    isEmergency = child.child(FIELD_EMERGENCY).getValue(Boolean::class.java) ?: child.child("favorite").getValue(Boolean::class.java) ?: false
                )
            }
            .sortedBy { it.id }
}
