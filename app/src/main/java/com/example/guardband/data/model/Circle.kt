package com.example.guardband.data.model

import com.example.guardband.utils.PersonNames

/**
 * A Circle: one wearer's band and the guardians who watch it. **Circles are
 * the only way one account sees another's band** (docs/circles.md).
 *
 * **One Circle per band (2026-12-10):** its [id] is its band's id, so
 * [bandId] always equals [id]. [ownerUid] is the wearer whose band it is;
 * every other member is a guardian. It is made when the band is paired (or
 * by the Home gate for a band paired before) and deleted when another band
 * is paired. A wearer can be a guardian in other people's Circles.
 *
 * **No name.** The app shows the wearer by [ownerShownName]: their display
 * name, or their first name while they have chosen none.
 *
 * Stored at `circles/{bandId}`; `memberCount` there is the 10-member cap the
 * Security Rules enforce.
 *
 * @param ownerName the wearer's name as its own member record carries it
 *   (`members/{ownerUid}/name`); "" when the record has none. The full name:
 *   never shown to another account as it is (2026-12-12), only through
 *   [ownerShownName], and for the initials of a face.
 * @param ownerNickname the wearer's chosen display name, the copy in its
 *   member record (`members/{ownerUid}/displayName`, 2026-12-12), or null.
 * @param inviteCode the owner's current invite code, or "" when there is none.
 *   Members other than the owner see it too (it is in the Circle record), but
 *   only the owner can create or revoke one.
 * @param inviteExpiresAt when [inviteCode] stops working, for display; 0 when
 *   there is none. The rules count 24 hours from the server's own time.
 * @param bandId the owner's band, or null for a record written before bands
 *   were required (none should exist).
 * @param primaryUids the primary guardians (2026-12-10), at most three, in
 *   slot order (`primaryGuardians/{0|1|2}`). Every member reads them with
 *   the Circle, which is how a guardian's phone learns its own tier. Empty
 *   by default: nobody is primary until the wearer says so.
 */
data class Circle(
    val id: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val ownerNickname: String? = null,
    val inviteCode: String = "",
    val inviteExpiresAt: Long = 0L,
    val createdAt: Long = 0L,
    val memberCount: Int = 0,
    val bandId: String? = null,
    val primaryUids: List<String> = emptyList()
) {
    /** The wearer as others see them: their display name, else their first name. */
    val ownerShownName: String get() = PersonNames.shown(ownerNickname, ownerName)

    companion object {
        /** The Security Rules' cap, owner included. */
        const val MAX_MEMBERS = 10
    }
}

/**
 * A member's role in one [Circle]: the owner is its [WEARER], everyone else a
 * [GUARDIAN]. Per Circle, so a wearer who joins a friend's Circle is a
 * guardian there.
 */
enum class CircleRole(val wire: String) {
    WEARER("wearer"),
    GUARDIAN("guardian");

    companion object {
        /** Anything that is not "wearer" reads as a guardian, the role with less in it. */
        fun fromWire(value: String?): CircleRole = if (value == WEARER.wire) WEARER else GUARDIAN
    }
}

/**
 * A member of a [Circle]. [displayName], [nickname] and [photoUrl] are the
 * copy the member keeps in its own member record, so nobody reads anybody
 * else's profile.
 *
 * @param displayName the member's **full** name (`members/{uid}/name`, the
 *   Google name). Never shown to others as it is: screens show [shownName].
 * @param nickname the display name the member chose (`members/{uid}/displayName`,
 *   2026-12-12), or null while they have chosen none.
 * @param deviceId the band to show for this member: the Circle's band for its
 *   [CircleRole.WEARER], null for a guardian (guardians' own bands, if they
 *   wear one, are not shared in a Circle they did not create).
 * @param isPrimary whether the wearer made this guardian a primary one
 *   ([Circle.primaryUids]); never the wearer.
 */
data class CircleMember(
    val uid: String,
    val displayName: String,
    val photoUrl: String? = null,
    val role: CircleRole = CircleRole.GUARDIAN,
    val deviceId: String? = null,
    val joinedAt: Long = 0L,
    val isCurrentUser: Boolean = false,
    val isPrimary: Boolean = false,
    val nickname: String? = null
) {
    /** How the member is shown: their display name, else their first name. */
    val shownName: String get() = PersonNames.shown(nickname, displayName)
}
