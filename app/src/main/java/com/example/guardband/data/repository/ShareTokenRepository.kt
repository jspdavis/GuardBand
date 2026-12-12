package com.example.guardband.data.repository

/**
 * The account's own band's share token ([ShareToken]; feature/web-share,
 * 2026-12-12): the key of the live incident page the band publishes during
 * a panic. docs/web-share.md.
 */
interface ShareTokenRepository {

    /**
     * The token of the band this account wears, writing a new one first if
     * the band has none (once: the rules make it write-once, so a second
     * phone racing this one reads the winner's).
     *
     * @return the token; `null` when the account wears no band; a
     * [BandError] when it could not be read or written (offline, or the
     * ruleset in the Console predates feature/web-share and refuses it).
     */
    suspend fun ensureShareToken(): Result<String?>
}
