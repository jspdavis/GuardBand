package com.example.guardband.data.model

/**
 * A band this account is linked to, and how.
 *
 * One account can wear a band and guard other wearers' bands, through their
 * Circles, at the same time, and a band can have many guardians
 * (docs/circles.md). The relation belongs to the link: `users/{uid}/role` is
 * only a UI hint for onboarding and decides nothing here.
 *
 * No name or nickname: that would be new stored data, which needs the Privacy
 * Notice first.
 *
 * @param deviceId the band's id, the key under `devices/`.
 * @param relation whether this account wears the band or watches it.
 */
data class PairedBand(
    val deviceId: String,
    val relation: BandRelation
)

/** How an account is linked to a band. */
enum class BandRelation {
    /** The account's own band: it is on this person's wrist. */
    WEARER,

    /** A band this account guards, through a Circle it is a member of. */
    WATCHER
}
