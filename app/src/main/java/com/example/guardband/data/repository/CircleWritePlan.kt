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
     * joined, the code it used (a guardian), and its own name and photo, cut
     * to what the rules accept. A blank name or a non-`https` photo is left out.
     */
    fun memberRecord(
        role: CircleRole,
        timestamp: Any,
        inviteCode: String?,
        name: String?,
        photoUrl: String?
    ): Map<String, Any> {
        val record = mutableMapOf<String, Any>(
            FIELD_ROLE to role.wire,
            FIELD_JOINED_AT to timestamp
        )
        inviteCode?.let { record[FIELD_INVITE_CODE] = it }
        name?.trim()?.take(MAX_MEMBER_NAME)?.takeIf { it.isNotEmpty() }?.let { record[FIELD_NAME] = it }
        photoUrl?.takeIf { it.startsWith("https://") && it.length <= MAX_PHOTO_URL }?.let { record[FIELD_PHOTO_URL] = it }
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
        timestamp: Any
    ): Map<String, Any?> = mapOf(
        "$NODE_CIRCLES/$bandId" to mapOf(
            FIELD_OWNER_UID to ownerUid,
            FIELD_BAND_ID to bandId,
            FIELD_CREATED_AT to timestamp,
            FIELD_MEMBER_COUNT to 1,
            NODE_MEMBERS to mapOf(
                ownerUid to memberRecord(CircleRole.WEARER, timestamp, inviteCode = null, ownerName, ownerPhotoUrl)
            )
        ),
        "$NODE_USER_CIRCLES/$ownerUid/$bandId" to true
    )

    /**
     * Ends [circle]: the Circle, every member's list entry, every guardian's
     * read access through it, and its live invite. The owner's own access is
     * its band ownership, which this leaves alone.
     */
    fun deletion(circle: Existing): Map<String, Any?> {
        val updates = linkedMapOf<String, Any?>("$NODE_CIRCLES/${circle.circleId}" to null)
        for (memberUid in circle.memberUids) {
            updates["$NODE_USER_CIRCLES/$memberUid/${circle.circleId}"] = null
            if (circle.bandId != null && memberUid != circle.ownerUid) {
                updates["$NODE_DEVICE_VIEWERS/${circle.bandId}/$memberUid/${circle.circleId}"] = null
            }
        }
        circle.activeInvite?.let { updates["$NODE_INVITES/$it"] = null }
        return updates
    }
}
