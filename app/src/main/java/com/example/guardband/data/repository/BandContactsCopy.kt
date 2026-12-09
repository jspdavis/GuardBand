package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact

/**
 * The band's copy of the wearer's contacts, `devices/{band}/contacts`
 * (2026-12-09): which contacts go on it, why the others do not, and its wire
 * shape. Pure, so every caller (a contact change, pairing) picks the same
 * contacts the same way.
 *
 * ```
 * devices/{band}/contacts
 *   updatedAt:  server timestamp (always written, so an empty list is still a list)
 *   wearerName: "Ana"            (first name only; absent when unknown)
 *   list:
 *     "0": { name, phone }       (keys 0 to 2 only; absent when nobody is texted)
 * ```
 *
 * **The selection:** the first [SafetyContactRules.MAX_CONTACTS] contacts,
 * in push-id order (the order they were added), whose number is one the band
 * may text and whose name is usable, skipping a number already taken. Nothing
 * stored is ever deleted to fit: the rest stay on the Safety tab with a
 * [NotTexted] reason.
 *
 * Push ids are written with an ASCII alphabet in ASCII order and start with a
 * timestamp, so a plain string sort is the order they were added.
 *
 * The Security Rules check this shape (docs/database-rules.md §12). Nothing
 * here logs.
 */
object BandContactsCopy {

    const val NODE_CONTACTS = "contacts"
    const val FIELD_UPDATED_AT = "updatedAt"
    const val FIELD_WEARER_NAME = "wearerName"
    const val FIELD_LIST = "list"
    const val FIELD_NAME = "name"
    const val FIELD_PHONE = "phone"

    /** In step with the `wearerName` rule. */
    const val MAX_WEARER_NAME_LENGTH = 40

    /** Why a stored contact is not on the band. */
    enum class NotTexted {
        /** [SafetyContactRules.MAX_CONTACTS] earlier contacts are on it already. */
        OVER_LIMIT,

        /** Its number is not one the band may text (a number from abroad, a landline). */
        NOT_PH_MOBILE,

        /** An earlier contact has the same number; the band texts it once. */
        DUPLICATE,

        /** Its stored name is blank or too long, which only an old record can be. */
        NAME_INVALID
    }

    /** One contact as the band stores it. [id] is the private copy's key, never written to the band. */
    data class Entry(val id: String, val name: String, val phone: String)

    /** Which contacts go on the band, in order, and why each other one does not. */
    data class Selection(
        val onBand: List<Entry>,
        val notTexted: Map<String, NotTexted>
    )

    /** The band's selection from every stored contact, [contacts] in any order. */
    fun select(contacts: List<EmergencyContact>): Selection {
        val onBand = mutableListOf<Entry>()
        val notTexted = linkedMapOf<String, NotTexted>()
        val numbers = mutableSetOf<String>()

        for (contact in contacts.sortedBy { it.id }) {
            val phone = SafetyContactRules.normalizePhone(contact.phone)
            val name = SafetyContactRules.normalizeName(contact.name)
            val reason = when {
                phone == null -> NotTexted.NOT_PH_MOBILE
                name == null -> NotTexted.NAME_INVALID
                phone in numbers -> NotTexted.DUPLICATE
                onBand.size >= SafetyContactRules.MAX_CONTACTS -> NotTexted.OVER_LIMIT
                else -> null
            }
            if (reason == null && phone != null && name != null) {
                onBand += Entry(contact.id, name, phone)
                numbers += phone
            } else if (reason != null) {
                notTexted[contact.id] = reason
            }
        }
        return Selection(onBand, notTexted)
    }

    /**
     * The first word of [profileName], at most [MAX_WEARER_NAME_LENGTH]
     * characters, or null when there is none. Only the first name goes on the
     * band: it is all the alert text needs.
     */
    fun wearerFirstName(profileName: String?): String? {
        val first = profileName?.trim()?.split(WHITESPACE)?.firstOrNull().orEmpty()
        var capped = first.take(MAX_WEARER_NAME_LENGTH)
        // Never leave half of a character that needs two UTF-16 units.
        if (capped.isNotEmpty() && capped.last().isHighSurrogate()) capped = capped.dropLast(1)
        return capped.ifEmpty { null }
    }

    /**
     * The whole `devices/{band}/contacts` node for [selection].
     *
     * [updatedAt] is the server-timestamp placeholder in the app; a parameter
     * so this stays free of Firebase types. The node is always written whole,
     * never a child at a time, so an old entry can never linger.
     */
    fun toWire(selection: Selection, wearerName: String?, updatedAt: Any): Map<String, Any> =
        buildMap {
            put(FIELD_UPDATED_AT, updatedAt)
            wearerName?.let { put(FIELD_WEARER_NAME, it) }
            if (selection.onBand.isNotEmpty()) {
                put(
                    FIELD_LIST,
                    selection.onBand.withIndex().associate { (index, entry) ->
                        index.toString() to mapOf(FIELD_NAME to entry.name, FIELD_PHONE to entry.phone)
                    }
                )
            }
        }

    private val WHITESPACE = Regex("""\s+""")
}
