package com.example.guardband.data.repository

import com.example.guardband.data.model.CircleRole

/**
 * The multi-path writes that make and end a band's Circle (2026-12-10: one
 * Circle per band, its id the band's id). Pure maps of path to value, so
 * [FirebaseBandRepository.claimBand] (a claim makes the new band's Circle and
 * deletes the old one in the same write) and [FirebaseCircleRepository]
 * (the Home gate's create, Delete Circle, Delete account) write exactly the
 * same thing, and a JVM test can check it.
 *
 * The Security Rules (RTDBS-RULES.md, `circles`) accept a create only for
 * `circles/{bandId}`, by the band's owner, with the owner as its only member
 * and `memberCount` 1, and only while absent. [timestamp] is
 * `ServerValue.TIMESTAMP` in the app and any marker in a test.
 *
 * Nothing here logs.
 */
object CircleWritePlan {

    const val NODE_CIRCLES = "circles"
    const val NODE_USER_CIRCLES = "userCircles"
    const val NODE_INVITES = "invites"
    const val NODE_DEVICE_VIEWERS = "deviceViewers"
    const val NODE_MEMBERS = "members"
    const val NODE_CIRCLE_PHONES = "circlePhones"
    const val NODE_PRIMARY_GUARDIANS = "primaryGuardians"

    const val FIELD_OWNER_UID = "ownerUid"
    const val FIELD_BAND_ID = "bandId"
    const val FIELD_CREATED_AT = "createdAt"
    const val FIELD_MEMBER_COUNT = "memberCount"
    const val FIELD_ACTIVE_INVITE = "activeInvite"
    const val FIELD_ACTIVE_INVITE_EXPIRES_AT = "activeInviteExpiresAt"
    const val FIELD_ROLE = "role"
    const val FIELD_JOINED_AT = "joinedAt"
    const val FIELD_INVITE_CODE = "inviteCode"
    const val FIELD_NAME = "name"
    const val FIELD_PHOTO_URL = "photoUrl"

    /** In step with the member record's `name` rule. */
    const val MAX_MEMBER_NAME = 100

    /** In step with the member record's `photoUrl` rule. */
    const val MAX_PHOTO_URL = 512

    /**
     * The primary guardian slots, in order (2026-12-10). Fixed keys, so the
     * cap of three is the structure: the rules cannot count children.
     */
    val PRIMARY_SLOTS: List<String> = listOf("0", "1", "2")

    /**
     * What is stored about a Circle that is about to be deleted: enough to
     * remove every entry it gave. [bandId] is the stored one (equal to
     * [circleId] for every Circle made since 2026-12-10).
     */
    data class Existing(
        val circleId: String,
        val ownerUid: String?,
        val bandId: String?,
        val memberUids: List<String>,
        val activeInvite: String?
    )

    /**
     * The member record an account writes for itself: its role, when it
     * joined, the code it used (a guardian), and its own name, display name
     * (2026-12-12) and photo, cut to what the rules accept. A blank name, a
     * display name the app would not store, or a non-`https` photo is left out.
     */
    fun memberRecord(
        role: CircleRole,
        timestamp: Any,
        inviteCode: String?,
        name: String?,
        photoUrl: String?,
        displayName: String? = null
    ): Map<String, Any> {
        val record = mutableMapOf<String, Any>(
            FIELD_ROLE to role.wire,
            FIELD_JOINED_AT to timestamp
        )
        inviteCode?.let { record[FIELD_INVITE_CODE] = it }
        name?.trim()?.take(MAX_MEMBER_NAME)?.takeIf { it.isNotEmpty() }?.let { record[FIELD_NAME] = it }
        photoUrl?.takeIf { it.startsWith("https://") && it.length <= MAX_PHOTO_URL }?.let { record[FIELD_PHOTO_URL] = it }
        DisplayNameWritePlan.storedForm(displayName)?.let { record[DisplayNameWritePlan.FIELD_DISPLAY_NAME] = it }
        return record
    }

    /**
     * [bandId]'s Circle, with [ownerUid] as its only member (the wearer), and
     * the owner's list entry. No invite: the owner makes one when they want one.
     */
    fun creation(
        bandId: String,
        ownerUid: String,
        ownerName: String?,
        ownerPhotoUrl: String?,
        timestamp: Any,
        ownerDisplayName: String? = null
    ): Map<String, Any?> = mapOf(
        "$NODE_CIRCLES/$bandId" to mapOf(
            FIELD_OWNER_UID to ownerUid,
            FIELD_BAND_ID to bandId,
            FIELD_CREATED_AT to timestamp,
            FIELD_MEMBER_COUNT to 1,
            NODE_MEMBERS to mapOf(
                ownerUid to memberRecord(
                    CircleRole.WEARER, timestamp, inviteCode = null, ownerName, ownerPhotoUrl, ownerDisplayName
                )
            )
        ),
        "$NODE_USER_CIRCLES/$ownerUid/$bandId" to true
    )

    /**
     * Ends [circle]: the Circle (its primary slots with it), every member's
     * list entry, every guardian's read access through it, the numbers its
     * guardians shared with the wearer, and its live invite. The owner's own
     * access is its band ownership, which this leaves alone.
     */
    fun deletion(circle: Existing): Map<String, Any?> {
        val updates = linkedMapOf<String, Any?>(
            "$NODE_CIRCLES/${circle.circleId}" to null,
            "$NODE_CIRCLE_PHONES/${circle.circleId}" to null
        )
        for (memberUid in circle.memberUids) {
            updates["$NODE_USER_CIRCLES/$memberUid/${circle.circleId}"] = null
            if (circle.bandId != null && memberUid != circle.ownerUid) {
                updates["$NODE_DEVICE_VIEWERS/${circle.bandId}/$memberUid/${circle.circleId}"] = null
            }
        }
        circle.activeInvite?.let { updates["$NODE_INVITES/$it"] = null }
        return updates
    }

    /**
     * A guardian joining [circleId] (whose band is [bandId]): its member
     * record, the count one up, its list entry, its read access, and, when it
     * has a number ([phone], stored form), the copy its wearer may read
     * (`circlePhones`). One write, so the rules see the membership the copy
     * needs.
     */
    fun join(
        circleId: String,
        bandId: String,
        uid: String,
        currentCount: Long,
        memberRecord: Map<String, Any>,
        phone: String?
    ): Map<String, Any?> = buildMap {
        put("$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid", memberRecord)
        put("$NODE_CIRCLES/$circleId/$FIELD_MEMBER_COUNT", currentCount + 1)
        put("$NODE_USER_CIRCLES/$uid/$circleId", true)
        put("$NODE_DEVICE_VIEWERS/$bandId/$uid/$circleId", true)
        if (phone != null) put("$NODE_CIRCLE_PHONES/$circleId/$uid", phone)
    }

    /**
     * One membership out, by leaving or by the owner's removal: the record,
     * the count one down, the list entry, the read access, the shared number
     * and every primary slot naming [memberUid] ([primarySlots] is slot to
     * uid, as stored). The rules refuse the removal without any of them.
     */
    fun membershipRemoval(
        circleId: String,
        bandId: String?,
        currentCount: Long,
        memberUid: String,
        primarySlots: Map<String, String>
    ): Map<String, Any?> = buildMap {
        put("$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$memberUid", null)
        put("$NODE_CIRCLES/$circleId/$FIELD_MEMBER_COUNT", currentCount - 1)
        put("$NODE_USER_CIRCLES/$memberUid/$circleId", null)
        if (bandId != null) put("$NODE_DEVICE_VIEWERS/$bandId/$memberUid/$circleId", null)
        put("$NODE_CIRCLE_PHONES/$circleId/$memberUid", null)
        putAll(primaryChange(circleId, primarySlots, memberUid, primary = false).orEmpty())
    }

    /**
     * Makes [memberUid] a primary guardian of [circleId] ([primary] true) or
     * not. [primarySlots] is slot to uid, as stored.
     *
     * Making one primary takes the first free slot, and is an empty map when
     * it already has one; null when all [PRIMARY_SLOTS] are taken. Clearing
     * deletes every slot naming it (empty when none does). Nobody is primary
     * by default.
     */
    fun primaryChange(
        circleId: String,
        primarySlots: Map<String, String>,
        memberUid: String,
        primary: Boolean
    ): Map<String, Any?>? {
        val base = "$NODE_CIRCLES/$circleId/$NODE_PRIMARY_GUARDIANS"
        if (!primary) {
            return primarySlots.filterValues { it == memberUid }.keys
                .filter { it in PRIMARY_SLOTS }
                .associate { "$base/$it" to null }
        }
        if (primarySlots.any { (slot, uid) -> slot in PRIMARY_SLOTS && uid == memberUid }) return emptyMap()
        val free = PRIMARY_SLOTS.firstOrNull { it !in primarySlots } ?: return null
        return mapOf("$base/$free" to memberUid)
    }

    /** The uids in [primarySlots], in slot order; anything outside the three slots is ignored. */
    fun primaryUids(primarySlots: Map<String, String>): List<String> =
        PRIMARY_SLOTS.mapNotNull { primarySlots[it] }.distinct()
}
