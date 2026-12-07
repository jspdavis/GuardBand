package com.example.guardband.data.repository

import java.security.SecureRandom

/**
 * What a Circle invite code looks like. **The one place that decides it**,
 * pure so it is a plain JVM test; `RTDBS-RULES.md` (`invites/$code`,
 * `activeInvite`, `members/$uid/inviteCode`) checks the same pattern and must
 * change with it.
 *
 * Eight characters from `A-Z` and `2-9`: 34^8, about 1.8 × 10^12 codes. Not six:
 * RTDB has no rate limiting, and a guessed code gives a stranger a wearer's
 * location for as long as they stay in the Circle. `0` and `1` are left out
 * because they read as `O` and `I`.
 *
 * A code is a bearer credential while it lives (24 hours): never log one.
 */
object InviteCode {

    const val LENGTH = 8
    const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ23456789"

    /** How long a code may be redeemed, counted by the rules from its server `createdAt`. */
    const val TTL_MS = 24 * 60 * 60 * 1000L

    private val PATTERN = Regex("^[A-Z2-9]{$LENGTH}$")

    /** Spaces and hyphens a person (or a share sheet) may have added. */
    private val SEPARATORS = Regex("[\\s-]")

    /**
     * The code in [text], or null when it cannot be one.
     *
     * Forgiving about what people type - lower case, spaces, `ABCD-EFGH` -
     * and strict about what is left: exactly [LENGTH] characters of
     * [ALPHABET]. A `0` or `1` is refused rather than guessed at.
     */
    fun normalize(text: String): String? =
        text.replace(SEPARATORS, "").uppercase().takeIf { PATTERN.matches(it) }

    /**
     * [code] as people read it aloud and type it: `ABCD-2345`. **Every screen
     * and the share message show this form** (2026-12-07): the invite step,
     * Manage Circle, the join field as it is typed ([asTyped]). It is stored
     * and sent in links as the bare 8 characters; [normalize] takes the hyphen
     * back out, so the display form can be typed as shown.
     */
    fun display(code: String): String =
        if (code.length == LENGTH) "${code.take(LENGTH / 2)}-${code.drop(LENGTH / 2)}" else code

    /**
     * What the join field shows while someone types: upper case, spaces and
     * hyphens dropped, at most [LENGTH] letters and digits, and the hyphen put
     * in once there is a fifth (`ABCD`, `ABCD-E`, `ABCD-EFGH`). A `0` or `1`
     * is kept, so [normalize] can refuse it with a message rather than the
     * field swallowing it.
     */
    fun asTyped(text: String): String {
        val chars = text.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(LENGTH)
        val half = LENGTH / 2
        return if (chars.length > half) "${chars.take(half)}-${chars.drop(half)}" else chars
    }

    /** A new random code. [SecureRandom], because the code is the credential. */
    fun generate(random: SecureRandom = SecureRandom()): String =
        buildString(LENGTH) {
            repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
}
