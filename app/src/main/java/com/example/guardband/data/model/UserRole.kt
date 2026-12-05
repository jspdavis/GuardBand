package com.example.guardband.data.model

/**
 * What an account said it is at its first sign-in: a starting point, not a
 * permission.
 *
 * Stored at `users/{uid}/role`. **Nothing trusts it for access.** What an
 * account can actually do comes from what it owns: an account that owns a
 * band can create Circles for it (the Security Rules check the band, not
 * this), and an account in a Circle can read that Circle's band. A guardian
 * who pairs a band later becomes a wearer ([BandRepository.claimBand]
 * [com.example.guardband.data.repository.BandRepository.claimBand] writes
 * both at once) and stays a guardian in every Circle it already joined.
 *
 * Listed in the order the role screen shows them: guardian first.
 */
enum class UserRole(val wire: String) {

    /** Watches other people's bands through the Circles it joins. Owns no band. */
    GUARDIAN("guardian"),

    /** Wears a band and owns the Circles that watch it. */
    WEARER("wearer");

    companion object {
        /** The stored value back to a role; anything else is no role at all. */
        fun fromWire(value: String?): UserRole? = entries.firstOrNull { it.wire == value }
    }
}
