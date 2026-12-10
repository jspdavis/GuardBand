package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact

/**
 * What a Safety tab contact may be (2026-12-09): the people the band texts
 * when its wearer presses the panic button. Pure Kotlin, no Android, so every
 * rule here is a plain JVM test.
 *
 * - **At most [MAX_CONTACTS] stored contacts.** The cap counts what is
 *   stored, not what is texted, so an account holding more (from before the
 *   cap) can edit and delete but not add.
 * - **Philippine mobile numbers only, for now**, stored as `+639XXXXXXXXX`.
 *   Each country is its own [PhoneCountry], and the Security Rules' phone
 *   pattern under `devices/{band}/contacts` has one branch per country too, so
 *   adding a country is one entry here and one branch there.
 * - **No two contacts with the same number.**
 * - **A name**, trimmed, 1 to [MAX_NAME_LENGTH] characters.
 * - **Not the account's own number** (2026-12-10), when it has one stored
 *   (`users/{uid}/phone`, [PhoneRepository]): the band texting its own
 *   wearer's phone helps nobody.
 *
 * This deliberately does **not** go through
 * [InputValidator.normalizePhoneToE164][com.example.guardband.utils.InputValidator.normalizePhoneToE164],
 * which still accepts any E.164 number and is left alone for the old
 * password sign-up path. The own-number check knows only the number the
 * account stored, which is unverified and optional; reading the SIM's needs
 * a permission the app does not ask for.
 *
 * Nothing here logs. A contact's number is a third party's personal data.
 */
object SafetyContactRules {

    /** The most contacts an account may store, and the most the band texts. */
    const val MAX_CONTACTS = 3

    /** In step with the `name` rule under both copies of the contacts. */
    const val MAX_NAME_LENGTH = 100

    /** Why a contact cannot be saved. */
    enum class Problem { FULL, NAME_MISSING, NAME_TOO_LONG, PHONE_INVALID, DUPLICATE, OWN_NUMBER }

    /** The verdict on what the editor collected. */
    sealed class Check {
        /** Ready to store: [name] trimmed, [phone] in its stored form. */
        data class Ok(val name: String, val phone: String) : Check()

        data class Refused(val problem: Problem) : Check()
    }

    /** One country's mobile numbers: how they are typed, and how they are stored. */
    interface PhoneCountry {
        /** [compact] (separators already stripped) in its stored form, or null when it is not one of this country's mobiles. */
        fun normalize(compact: String): String?
    }

    /**
     * A Philippine mobile: `09XXXXXXXXX`, `9XXXXXXXXX`, `639XXXXXXXXX` and
     * `+639XXXXXXXXX` all become `+639XXXXXXXXX`.
     */
    object Philippines : PhoneCountry {
        private val STORED = Regex("""^\+639[0-9]{9}$""")

        override fun normalize(compact: String): String? {
            val candidate = when {
                compact.startsWith("+63") -> compact
                compact.startsWith("63") -> "+$compact"
                compact.startsWith("09") -> "+63" + compact.substring(1)
                compact.startsWith("9") -> "+63$compact"
                else -> return null
            }
            return candidate.takeIf { STORED.matches(it) }
        }
    }

    /** Every country a contact's number may belong to. One entry today. */
    private val COUNTRIES: List<PhoneCountry> = listOf(Philippines)

    /** Separators people type inside a number; stripped before it is read. */
    private const val SEPARATORS = "-().‐–"

    /** [raw] in its stored form, or null when it is not a number the band may text. */
    fun normalizePhone(raw: String): String? {
        val compact = raw.filterNot { it.isWhitespace() || it in SEPARATORS }
        return COUNTRIES.firstNotNullOfOrNull { it.normalize(compact) }
    }

    /** [raw] trimmed, or null when it is blank or longer than [MAX_NAME_LENGTH]. */
    fun normalizeName(raw: String): String? =
        raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH }

    /** True while another contact may be added to [storedCount] stored ones. */
    fun canAdd(storedCount: Int): Boolean = storedCount < MAX_CONTACTS

    /**
     * True when [phone] (already normalised) is the number of a contact in
     * [contacts] other than [exceptId]. Stored numbers are compared in their
     * normalised form, so an old record kept in another spelling still counts.
     */
    fun isDuplicate(phone: String, contacts: List<EmergencyContact>, exceptId: String = ""): Boolean =
        contacts.any { it.id != exceptId && (normalizePhone(it.phone) ?: it.phone) == phone }

    /**
     * The verdict on a contact the editor collected.
     *
     * [editingId] is blank for a new contact, which is refused with
     * [Problem.FULL] once [contacts] holds [MAX_CONTACTS] or more; an edit is
     * never refused for the count. [ownPhone] is the account's own number,
     * in its stored form, or null when it has none.
     */
    fun check(
        name: String,
        phone: String,
        contacts: List<EmergencyContact>,
        editingId: String = "",
        ownPhone: String? = null
    ): Check {
        if (editingId.isBlank() && !canAdd(contacts.size)) return Check.Refused(Problem.FULL)

        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Check.Refused(Problem.NAME_MISSING)
        if (trimmed.length > MAX_NAME_LENGTH) return Check.Refused(Problem.NAME_TOO_LONG)

        val stored = normalizePhone(phone) ?: return Check.Refused(Problem.PHONE_INVALID)
        if (isDuplicate(stored, contacts, exceptId = editingId)) return Check.Refused(Problem.DUPLICATE)
        if (ownPhone != null && stored == normalizePhone(ownPhone)) return Check.Refused(Problem.OWN_NUMBER)

        return Check.Ok(trimmed, stored)
    }
}
