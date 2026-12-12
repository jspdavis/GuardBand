package com.example.guardband.ui.consent

import com.example.guardband.data.model.ConsentRecord

/**
 * Whether a signed-in account must agree before it may use the app. Pure, so
 * it is a plain JVM test.
 *
 * **A missing record, or one older than [MINIMUM_VERSION] (2026-12-06).**
 * Notice 1.5 changed what other people can see (a Circle member's name and
 * Google photo), so an account that agreed to 1.4 or earlier is sent to the
 * consent screen once; agreeing there stores
 * [CONSENT_VERSION][com.example.guardband.data.repository.UserProfileRepository.CONSENT_VERSION]
 * and lets it through from then on. No extra read: the Home gate already has
 * the record. Raised to 1.6 (2026-12-10): the band now holds a copy of the
 * wearer's contacts and first name, which the band itself can read.
 * Raised to 1.9 (2026-12-12): during a panic the band publishes the
 * wearer's first name, live position and battery on a web page anyone
 * holding the band's tracking link can open (docs/web-share.md).
 *
 * [MINIMUM_VERSION] is **not** `CONSENT_VERSION`. A bump that changes only
 * wording, or that adds nothing anyone has to agree to again, raises
 * `CONSENT_VERSION` alone. Raise this one only when existing accounts must
 * agree again, and never above `CONSENT_VERSION`, or nobody could get in.
 *
 * Takes the record, never a failed read: the caller handles "could not tell"
 * separately, because treating it as "no record" would put everybody on a bad
 * network in front of the consent screen.
 */
object ConsentGate {

    /** The oldest notice version an account may keep using the app on. */
    const val MINIMUM_VERSION = "1.9"

    fun needsConsent(record: ConsentRecord?): Boolean =
        record == null || isOlder(record.version, MINIMUM_VERSION)

    /**
     * Whether [version] comes before [than], comparing `major.minor` as
     * numbers, so `"1.10"` follows `"1.9"`. A version that does not parse
     * counts as older: agreeing again is the safe answer, and the write that
     * follows stores a good one.
     */
    fun isOlder(version: String, than: String): Boolean {
        val mine = parse(version) ?: return true
        val theirs = parse(than) ?: return false
        return compareValuesBy(mine, theirs, { it.first }, { it.second }) < 0
    }

    private fun parse(version: String): Pair<Int, Int>? {
        val parts = version.trim().split('.')
        if (parts.size != 2) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = parts[1].toIntOrNull() ?: return null
        if (major < 0 || minor < 0) return null
        return major to minor
    }
}
