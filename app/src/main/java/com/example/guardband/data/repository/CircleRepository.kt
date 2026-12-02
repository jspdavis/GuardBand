package com.example.guardband.data.repository

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import kotlinx.coroutines.flow.Flow

/**
 * Life360-style Circle management and live membership observation.
 *
 * Circles group user accounts (not individual devices directly). Each
 * member's paired band is resolved dynamically through `users/{uid}/bands`,
 * so replacing a band preserves Circle membership.
 *
 * Nothing here logs a uid, name, code, or coordinate.
 */
interface CircleRepository {

    /**
     * Live list of all Circles the signed-in user belongs to.
     * Emits an empty list when signed out or not in any Circle.
     */
    fun observeMyCircles(): Flow<Result<List<Circle>>>

    /**
     * Live list of all members in [circleId], including their profile names,
     * vetted photo URLs, roles, and currently paired band IDs.
     *
     * Attaches listeners scoped to [circleId] and detaches all listeners when
     * the flow is cancelled (e.g. when switching Circles or leaving Track).
     */
    fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>>

    /**
     * Creates a new Circle with [name], assigns the creator as [CircleRole.ADMIN],
     * generates a unique invitation code, and persists membership in Firebase.
     */
    suspend fun createCircle(name: String): Result<Circle>

    /**
     * Validates [code] in Firebase, rejects invalid/expired codes and
     * duplicate memberships, and adds the current user to the Circle.
     */
    suspend fun joinCircleByCode(code: String): Result<Circle>

    /** Renames [circleId] to [newName]. Allowed only for the Circle owner/admin. */
    suspend fun renameCircle(circleId: String, newName: String): Result<Unit>

    /** Generates a fresh invitation code for [circleId]. Allowed only for the owner/admin. */
    suspend fun regenerateInviteCode(circleId: String): Result<String>

    /**
     * Removes [memberUid] from [circleId]. Allowed only for the owner/admin.
     * The removed member immediately loses access to the Circle's shared data.
     */
    suspend fun removeMember(circleId: String, memberUid: String): Result<Unit>

    /**
     * Removes the signed-in user from [circleId]. If the owner leaves while
     * other members remain, ownership transfers to the longest-standing member;
     * if they were the last member, the Circle and its invite code are deleted.
     */
    suspend fun leaveCircle(circleId: String): Result<Unit>
}

/** Typed errors surfaced by [CircleRepository]. Carries no Firebase text. */
sealed class CircleError : Exception() {
    object NotSignedIn : CircleError()
    object InvalidName : CircleError()
    object CodeNotFound : CircleError()
    object CodeExpired : CircleError()
    object AlreadyMember : CircleError()
    object NotMember : CircleError()
    object NotAuthorized : CircleError()
    object PermissionDenied : CircleError()
    object Network : CircleError()

    override fun fillInStackTrace(): Throwable = this
}
