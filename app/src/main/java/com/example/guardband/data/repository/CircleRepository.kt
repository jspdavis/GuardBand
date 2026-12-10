package com.example.guardband.data.repository

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import kotlinx.coroutines.flow.Flow

/**
 * Circles: **the only way one account sees another account's band**
 * (docs/circles.md). **One Circle per band** (2026-12-10): its id is the
 * band's id, it is made with the pairing ([BandRepository.claimBand]) or by
 * [ensureOwnCircle], and it has no name. Everyone in it but the wearer is a
 * guardian who joined with an invite code.
 *
 * Every write that changes who may read a band is **one atomic multi-path
 * update** carrying the membership, `memberCount`, the member's
 * `userCircles` entry and its `deviceViewers` entry together, because the
 * Security Rules refuse any of them alone (RTDBS-RULES.md, "circles").
 *
 * Nothing here logs a uid, a name, an invite code or a band id.
 */
interface CircleRepository {

    /** Every Circle the signed-in account is in, owned or joined. Empty when signed out. */
    fun observeMyCircles(): Flow<Result<List<Circle>>>

    /**
     * The members of [circleId], from the Circle record alone (each member keeps
     * its own name and photo there). Fails with [CircleError.NotMember] once the
     * account is no longer in it.
     */
    fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>>

    /**
     * Makes the account's band's Circle if it is absent, never overwriting
     * one ([OwnCircle]): the Home gate's job for a band paired before
     * 2026-12-10, and a pairing whose Circle did not land. No invite:
     * [regenerateInviteCode] makes one. [OwnCircle.Outcome.NO_BAND] when the
     * account wears no band (guardians make no Circle).
     */
    suspend fun ensureOwnCircle(): Result<OwnCircle.Outcome>

    /**
     * Joins the Circle [code] belongs to, as a guardian. Fails with
     * [CircleError.CodeNotFound] (malformed, unknown or revoked),
     * [CircleError.CodeExpired], [CircleError.AlreadyMember] or
     * [CircleError.CircleFull].
     */
    suspend fun joinCircleByCode(code: String): Result<Circle>

    /**
     * The Circle [code] invites to, **when the signed-in account is already
     * in it**, as its owner or a guardian; null when it is not, or when the
     * code names no Circle. Asked before Join is offered (a typed code, a
     * `/join` link, 2026-12-07), so a member is never offered a second join.
     * Reads the invite, the account's own `userCircles` entry and then the
     * Circle; writes nothing.
     */
    suspend fun circleAlreadyJoined(code: String): Result<Circle?>

    /**
     * Makes a new invite code for [circleId], valid for 24 hours, and revokes
     * the one before it. Owner only. Returns the code. Its expiry is worked
     * out from the server's time ([ServerTime]); when that can't be had, fails
     * with [CircleError.ClockUnavailable] rather than trust the phone's clock.
     */
    suspend fun regenerateInviteCode(circleId: String): Result<String>

    /** Revokes [circleId]'s current code, if any. Owner only. */
    suspend fun revokeInvite(circleId: String): Result<Unit>

    /**
     * Removes [memberUid] from [circleId], with the read access the membership
     * gave, and **revokes the current code** so they cannot rejoin with it.
     * Owner only; the owner cannot remove itself.
     */
    suspend fun removeMember(circleId: String, memberUid: String): Result<Unit>

    /**
     * The signed-in account leaves [circleId] and loses the read access it gave.
     * The owner cannot leave ([CircleError.OwnerCannotLeave]): it deletes the
     * Circle instead ([deleteCircle]).
     */
    suspend fun leaveCircle(circleId: String): Result<Unit>

    /** Deletes [circleId] and every member's access through it. Owner only. */
    suspend fun deleteCircle(circleId: String): Result<Unit>

    /**
     * Makes the guardian [memberUid] a primary guardian of [circleId], or
     * not (2026-12-10). Owner only. At most three: a fourth fails with
     * [CircleError.PrimaryFull]. [CircleError.NotMember] when [memberUid] is
     * not a guardian of it. Already so is success.
     */
    suspend fun setPrimary(circleId: String, memberUid: String, primary: Boolean): Result<Unit>

    /**
     * The signed-in guardian stops being a primary guardian of [circleId]
     * (it may drop its own slot; only the wearer can give one). Not primary
     * is success.
     */
    suspend fun stepDownAsPrimary(circleId: String): Result<Unit>

    /**
     * The numbers [circleId]'s guardians shared with its wearer, by uid,
     * stored form (`circlePhones`). Owner only; a one-shot read. A guardian
     * with no number is absent.
     */
    suspend fun sharedPhones(circleId: String): Result<Map<String, String>>

    /**
     * Brings the account's own entries up to date in every Circle it is in:
     * the name and photo in its member record, and the `deviceViewers` entry a
     * guardian membership gives (healing one a band change left behind).
     * Best effort; safe to call on every launch.
     */
    suspend fun refreshMyMemberships(): Result<Unit>

    /**
     * For Delete account, **before** the Auth user is deleted (nothing can
     * write for the account afterwards): deletes every Circle it owns and
     * leaves every other. Safe to run again after a partial failure.
     */
    suspend fun removeAccountFromCircles(): Result<Unit>
}

/** Typed errors surfaced by [CircleRepository]. Carries no Firebase text. */
sealed class CircleError : Exception() {
    object NotSignedIn : CircleError()
    object NoBand : CircleError()
    object CodeNotFound : CircleError()
    object CodeExpired : CircleError()
    object AlreadyMember : CircleError()
    object CircleFull : CircleError()
    object NotMember : CircleError()
    object NotAuthorized : CircleError()
    object OwnerCannotLeave : CircleError()

    /** Three primary guardians already: one must be cleared first. */
    object PrimaryFull : CircleError()
    object PermissionDenied : CircleError()
    object Network : CircleError()

    /**
     * The server's time could not be worked out ([ServerTime]), so an invite's
     * expiry can't be written. Worded as "check your phone's date and time".
     */
    object ClockUnavailable : CircleError()

    override fun fillInStackTrace(): Throwable = this
}
