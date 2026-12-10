package com.example.guardband.data.repository

/**
 * The account's own mobile number (2026-12-10), as one pure step: what may
 * be stored, and the multi-path update that stores it.
 *
 * **One write carries every copy.** The private number is
 * `users/{uid}/phone`; each Circle the account guards holds a copy its
 * wearer may read, `circlePhones/{circle}/{uid}` (RTDBS-RULES.md,
 * `circlePhones`). Changing or removing the number rewrites all of them in
 * the same `updateChildren`, so no wearer keeps an old number.
 *
 * **Unverified.** It is what the person typed (or what their Firebase
 * account carried): nothing checks they hold it. It is never shown as
 * verified, and nothing relies on it being theirs.
 *
 * Same rule as the Safety tab's contacts ([SafetyContactRules.normalizePhone]):
 * a Philippine mobile, stored `+639XXXXXXXXX`.
 *
 * Nothing here logs.
 */
object PhoneWritePlan {

    const val NODE_USERS = "users"
    const val FIELD_PHONE = "phone"

    /** What [savePhone][PhoneRepository.savePhone] was asked to store. */
    sealed class Input {
        /** No number: the stored one (and every copy) goes. */
        object Remove : Input()

        /** [phone] in its stored form. */
        data class Store(val phone: String) : Input()

        /** Not a Philippine mobile: nothing is written. */
        object Invalid : Input()
    }

    /** [raw] read as an [Input]: blank is [Input.Remove]. */
    fun inputOf(raw: String?): Input {
        if (raw.isNullOrBlank()) return Input.Remove
        return SafetyContactRules.normalizePhone(raw)?.let { Input.Store(it) } ?: Input.Invalid
    }

    /**
     * A stored or account number in its stored form, or null when there is
     * none or it is not a Philippine mobile (an old sign-up's number from
     * abroad reads as none: the app cannot store it again).
     */
    fun storedForm(raw: Any?): String? = (raw as? String)?.let(SafetyContactRules::normalizePhone)

    /**
     * The update that stores [phone] (null removes it) for [uid], with the
     * copy in every Circle of [guardedCircleIds] (the Circles it is a guardian
     * of; never the one it owns).
     */
    fun paths(uid: String, phone: String?, guardedCircleIds: Collection<String>): Map<String, Any?> = buildMap {
        put("$NODE_USERS/$uid/$FIELD_PHONE", phone)
        for (circleId in guardedCircleIds) {
            put("${CircleWritePlan.NODE_CIRCLE_PHONES}/$circleId/$uid", phone)
        }
    }
}
