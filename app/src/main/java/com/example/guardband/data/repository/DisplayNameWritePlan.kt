package com.example.guardband.data.repository

/**
 * The account's display name (2026-12-12), as one pure step: what may be
 * stored, and the multi-path update that stores it.
 *
 * **A nickname the account chooses for itself, shown to its Circles in place
 * of its name.** Until one is chosen it is the account's first name
 * ([com.example.guardband.utils.PersonNames.shown]), worked out on the phone
 * that shows it: nothing is stored for the default, so no account needs a
 * backfill and clearing the field simply removes the stored one.
 *
 * **One write carries every copy.** The private value is
 * `users/{uid}/displayName`; every Circle the account is in (its own as the
 * wearer, and each one it guards) holds a copy in the account's own member
 * record, `circles/{circle}/members/{uid}/displayName`, because nobody reads
 * anybody else's profile. Changing or removing it rewrites all of them in the
 * same `updateChildren`, so no Circle keeps an old one. A join and a Circle's
 * creation write the copy too, and the Home gate's refresh
 * ([CircleRepository.refreshMyMemberships]) mends any that missed a change.
 *
 * **Not the band's text.** The band's copy of the contacts keeps the wearer's
 * first name (`BandContactsCopy.wearerName`): an emergency contact may not
 * know the nickname.
 *
 * Covered by Privacy Notice 1.8. Nothing here logs.
 */
object DisplayNameWritePlan {

    const val FIELD_DISPLAY_NAME = "displayName"

    /** In step with both `displayName` rules (RTDBS-RULES.md). */
    const val MAX_LENGTH = 20

    /** What [saveDisplayName][DisplayNameRepository.saveDisplayName] was asked to store. */
    sealed class Input {
        /** No display name: the first name shows again, and every copy goes. */
        object Reset : Input()

        /** [name], trimmed, its inner spaces collapsed to one. */
        data class Store(val name: String) : Input()

        /** Longer than [MAX_LENGTH] once tidied: nothing is written. */
        object TooLong : Input()

        /** Holds a control character (a line break, a tab): nothing is written. */
        object Invalid : Input()
    }

    /** [raw] read as an [Input]: blank is [Input.Reset]. */
    fun inputOf(raw: String?): Input {
        if (raw.isNullOrBlank()) return Input.Reset
        if (raw.trim().any { it.isISOControl() }) return Input.Invalid
        val tidy = tidy(raw)
        return if (tidy.length > MAX_LENGTH) Input.TooLong else Input.Store(tidy)
    }

    /**
     * A stored display name, or null when there is none or it is not one the
     * app would store (blank, too long, not a string): the first name shows
     * then, as for an account that never chose one.
     */
    fun storedForm(raw: Any?): String? {
        val text = raw as? String ?: return null
        if (text.isBlank()) return null
        if (text.any { it.isISOControl() }) return null
        return tidy(text).takeIf { it.length <= MAX_LENGTH }
    }

    /**
     * The update that stores [name] (null removes it) for [uid], with the copy
     * in every Circle of [circleIds] (every Circle the account is a member of,
     * its own included).
     */
    fun paths(uid: String, name: String?, circleIds: Collection<String>): Map<String, Any?> = buildMap {
        put("${PhoneWritePlan.NODE_USERS}/$uid/$FIELD_DISPLAY_NAME", name)
        for (circleId in circleIds) {
            put("${CircleWritePlan.NODE_CIRCLES}/$circleId/${CircleWritePlan.NODE_MEMBERS}/$uid/$FIELD_DISPLAY_NAME", name)
        }
    }

    private fun tidy(raw: String): String = raw.trim().replace(WHITESPACE, " ")

    private val WHITESPACE = Regex("\\s+")
}
