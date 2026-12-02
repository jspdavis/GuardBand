package com.example.guardband.data.model

/**
 * A Life360-style Circle containing multiple users whose paired GuardBands
 * can be monitored together on a shared map.
 *
 * Membership is tied to user accounts (`circles/{id}/members/{uid}`), not
 * directly to devices: each member's current band is resolved via their
 * `users/{uid}/bands` relationship so replacing a band preserves Circle
 * membership.
 */
data class Circle(
    val id: String = "",
    val name: String = "",
    val ownerUid: String = "",
    val inviteCode: String = "",
    val inviteExpiresAt: Long = 0L,
    val createdAt: Long = 0L,
    val memberCount: Int = 0
)

/** Role of a member within a [Circle]. */
enum class CircleRole {
    ADMIN,
    MEMBER;

    companion object {
        fun fromWire(value: String?): CircleRole =
            if (value.equals("admin", ignoreCase = true)) ADMIN else MEMBER
    }
}

/**
 * A member of a [Circle], combining their membership metadata with their
 * profile (`name`, `photoUrl`) and currently paired band (`deviceId`).
 */
data class CircleMember(
    val uid: String,
    val displayName: String,
    val photoUrl: String? = null,
    val role: CircleRole = CircleRole.MEMBER,
    val deviceId: String? = null,
    val joinedAt: Long = 0L,
    val isCurrentUser: Boolean = false
)
