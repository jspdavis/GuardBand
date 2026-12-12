package com.example.guardband.data.repository

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [CircleRepository] on the Realtime Database.
 *
 * Paths (RTDBS-RULES.md is the authority for who may write each):
 * - `circles/{band}`: `ownerUid, bandId, createdAt, memberCount,
 *   activeInvite, activeInviteExpiresAt, members/{uid}`. One per band, its
 *   id the band's id, no name (2026-12-10); [CircleWritePlan] builds its
 *   create and its delete.
 * - `circles/{c}/members/{uid}`: `role, joinedAt, inviteCode, name, photoUrl`
 * - `userCircles/{uid}/{c}`: `true`
 * - `invites/{code}`: `circleId, bandId, createdBy, createdAt, expiresAt`
 * - `deviceViewers/{band}/{uid}/{c}`: `true`
 * - `circles/{c}/primaryGuardians/{0|1|2}`: a guardian's uid (2026-12-10)
 * - `circlePhones/{c}/{uid}`: a guardian's number, for the wearer only
 *   (2026-12-10); written with the join, removed with the membership
 *
 * **Every change of who may read a band is one multi-path update**: the
 * rules refuse a membership without its `memberCount` step and its
 * `deviceViewers` entry, and a leave that keeps the entry. A write that
 * moves `memberCount` is retried once on a refusal, because the usual cause
 * is another join landing between the read and the write.
 *
 * Nothing here logs a uid, a name, an invite code or a band id.
 */
class FirebaseCircleRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth,
    private val clock: () -> Long = System::currentTimeMillis
) : CircleRepository {

    private val root: DatabaseReference get() = database.reference

    // ── Reads ────────────────────────────────────────────────────────────────

    override fun observeMyCircles(): Flow<Result<List<Circle>>> {
        val uid = auth.currentUser?.uid ?: return flowOf(Result.success(emptyList()))
        return callbackFlow {
            val indexRef = root.child(NODE_USER_CIRCLES).child(uid)
            val circleListeners = mutableMapOf<String, Pair<DatabaseReference, ValueEventListener>>()
            val circles = linkedMapOf<String, Circle>()
            // Circles whose listener has answered once (data, gone, or refused).
            val answered = mutableSetOf<String>()
            var knownIds: List<String>? = null

            // Only once every listed Circle has answered: a list missing a
            // Circle that simply had not loaded yet would read as "not a
            // member", and Track would forget the view it was told to reopen.
            fun emitCurrent() {
                val ids = knownIds ?: return
                if (ids.any { it !in answered }) return
                val ordered = ids.mapNotNull { circles[it] }
                    .sortedWith(compareBy<Circle> { it.createdAt }.thenBy { it.ownerName.lowercase() })
                trySend(Result.success(ordered))
            }

            fun syncListeners(ids: List<String>) {
                val wanted = ids.toSet()
                val existing = circleListeners.iterator()
                while (existing.hasNext()) {
                    val (cid, pair) = existing.next()
                    if (cid !in wanted) {
                        pair.first.removeEventListener(pair.second)
                        circles.remove(cid)
                        answered.remove(cid)
                        existing.remove()
                    }
                }
                answered.retainAll(wanted)
                for (cid in ids) {
                    if (cid in circleListeners) continue
                    val ref = root.child(NODE_CIRCLES).child(cid)
                    val listener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            if (!snapshot.exists() || !snapshot.child(NODE_MEMBERS).hasChild(uid)) {
                                circles.remove(cid)
                            } else {
                                circles[cid] = parseCircle(cid, snapshot)
                            }
                            answered += cid
                            emitCurrent()
                        }

                        override fun onCancelled(error: DatabaseError) {
                            // Removed from the Circle, or it was deleted: drop it.
                            // The server has already ended this listener, so it
                            // is forgotten too; a later rejoin listens afresh.
                            circles.remove(cid)
                            answered += cid
                            circleListeners.remove(cid)
                            emitCurrent()
                        }
                    }
                    ref.addValueEventListener(listener)
                    circleListeners[cid] = ref to listener
                }
                // Also when the index only lost an id: the list without it is
                // news (it used to wait for some other Circle to change).
                emitCurrent()
            }

            val indexListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val ids = snapshot.children.mapNotNull { it.key }
                    knownIds = ids
                    syncListeners(ids)
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(Result.failure(mapError(error)))
                }
            }

            indexRef.addValueEventListener(indexListener)
            awaitClose {
                indexRef.removeEventListener(indexListener)
                circleListeners.values.forEach { (ref, l) -> ref.removeEventListener(l) }
                circleListeners.clear()
            }
        }.distinctUntilChanged()
    }

    override fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>> {
        val myUid = auth.currentUser?.uid ?: return flowOf(Result.failure(CircleError.NotSignedIn))
        if (circleId.isBlank()) return flowOf(Result.success(emptyList()))

        return callbackFlow {
            val circleRef = root.child(NODE_CIRCLES).child(circleId)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!snapshot.exists() || !snapshot.child(NODE_MEMBERS).hasChild(myUid)) {
                        trySend(Result.failure(CircleError.NotMember))
                    } else {
                        trySend(Result.success(parseMembers(snapshot, myUid)))
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    // A member who was removed loses the read: that is NotMember.
                    trySend(
                        Result.failure(
                            if (error.code == DatabaseError.PERMISSION_DENIED) CircleError.NotMember
                            else mapError(error)
                        )
                    )
                }
            }
            circleRef.addValueEventListener(listener)
            awaitClose { circleRef.removeEventListener(listener) }
        }.distinctUntilChanged()
    }

    // ── Owner: the band's Circle, invite, remove, delete ────────────────────

    /**
     * The band's owner may read its Circle even while it is absent (the
     * rules' band-owner read branch), so "absent" here is a real answer, not
     * a refusal. A refused or failed read is a failure: never "absent".
     */
    override suspend fun ensureOwnCircle(): Result<OwnCircle.Outcome> = circleResult {
        val uid = requireUid()
        val band = root.child(NODE_USERS).child(uid).child(FIELD_BAND).readOnce().value as? String
            ?: return@circleResult OwnCircle.Outcome.NO_BAND
        OwnCircle.ensure(
            exists = {
                runCatching { root.child(NODE_CIRCLES).child(band).readOnce().exists() }
                    .onFailure { if (it is CancellationException) throw it }
            },
            create = {
                runCatching {
                    root.updatePaths(
                        CircleWritePlan.creation(
                            band, uid, myName(), myPhotoUrl(), ServerValue.TIMESTAMP, myDisplayName(uid)
                        )
                    )
                }.onFailure { if (it is CancellationException) throw it }
            }
        ).getOrThrow()
    }

    override suspend fun regenerateInviteCode(circleId: String): Result<String> = circleResult {
        val uid = requireUid()
        val circle = requireOwnedCircle(circleId)
        val band = circle.child(FIELD_BAND_ID).value as? String ?: throw CircleError.NoBand
        val oldCode = circle.child(FIELD_ACTIVE_INVITE).value as? String
        val code = allocateUnusedCode()
        // The server's now, not the phone's: the rules cap expiresAt at the
        // server's now + 25 h. The reads above mean the connection is up, so
        // the offset is current.
        val expiresAt = (serverNowOrNull() ?: throw CircleError.ClockUnavailable) + InviteCode.TTL_MS

        val updates = mutableMapOf<String, Any?>(
            "$NODE_INVITES/$code" to mapOf(
                FIELD_CIRCLE_ID to circleId,
                FIELD_BAND_ID to band,
                FIELD_CREATED_BY to uid,
                FIELD_CREATED_AT to ServerValue.TIMESTAMP,
                FIELD_EXPIRES_AT to expiresAt
            ),
            "$NODE_CIRCLES/$circleId/$FIELD_ACTIVE_INVITE" to code,
            "$NODE_CIRCLES/$circleId/$FIELD_ACTIVE_INVITE_EXPIRES_AT" to expiresAt
        )
        if (oldCode != null && oldCode != code) updates["$NODE_INVITES/$oldCode"] = null
        root.updatePaths(updates)
        code
    }

    override suspend fun revokeInvite(circleId: String): Result<Unit> = circleResult {
        val circle = requireOwnedCircle(circleId)
        val updates = mutableMapOf<String, Any?>()
        revokeInto(updates, circleId, circle)
        if (updates.isNotEmpty()) root.updatePaths(updates)
    }

    override suspend fun removeMember(circleId: String, memberUid: String): Result<Unit> = circleResult {
        val uid = requireUid()
        if (memberUid == uid) throw CircleError.NotAuthorized
        retryOnceIfRefused {
            val circle = requireOwnedCircle(circleId)
            if (!circle.child(NODE_MEMBERS).hasChild(memberUid)) return@retryOnceIfRefused
            val ackDeletions = ackDeletionsOf(circle.child(FIELD_BAND_ID).value as? String, memberUid)
            val updates = mutableMapOf<String, Any?>()
            membershipRemovalInto(updates, circleId, circle, memberUid)
            revokeInto(updates, circleId, circle)
            root.updatePaths(updates)
            clearAcksLater(ackDeletions)
        }
    }

    override suspend fun deleteCircle(circleId: String): Result<Unit> = circleResult {
        val circle = requireOwnedCircle(circleId)
        root.updatePaths(circleDeletion(circleId, circle))
    }

    override suspend fun setPrimary(circleId: String, memberUid: String, primary: Boolean): Result<Unit> =
        circleResult {
            val uid = requireUid()
            if (memberUid == uid) throw CircleError.NotAuthorized
            val circle = requireOwnedCircle(circleId)
            val role = circle.child(NODE_MEMBERS).child(memberUid).child(FIELD_ROLE).value as? String
            if (primary && role != CircleRole.GUARDIAN.wire) throw CircleError.NotMember
            val updates = CircleWritePlan.primaryChange(circleId, primarySlotsOf(circle), memberUid, primary)
                ?: throw CircleError.PrimaryFull
            if (updates.isNotEmpty()) root.updatePaths(updates)
        }

    override suspend fun stepDownAsPrimary(circleId: String): Result<Unit> = circleResult {
        val uid = requireUid()
        val circle = readCircleOrNull(circleId) ?: throw CircleError.NotMember
        val updates = CircleWritePlan.primaryChange(circleId, primarySlotsOf(circle), uid, primary = false)
            .orEmpty()
        if (updates.isNotEmpty()) root.updatePaths(updates)
    }

    override suspend fun sharedPhones(circleId: String): Result<Map<String, String>> = circleResult {
        requireOwnedCircle(circleId)
        root.child(CircleWritePlan.NODE_CIRCLE_PHONES).child(circleId).readOnce().children
            .mapNotNull { child ->
                val uid = child.key ?: return@mapNotNull null
                val phone = (child.value as? String)?.let(SafetyContactRules::normalizePhone)
                    ?: return@mapNotNull null
                uid to phone
            }
            .toMap()
    }

    // ── Guardian: join, leave ────────────────────────────────────────────────

    override suspend fun joinCircleByCode(code: String): Result<Circle> = circleResult {
        val uid = requireUid()
        val normalized = InviteCode.normalize(code) ?: throw CircleError.CodeNotFound

        val invite = root.child(NODE_INVITES).child(normalized).readOnce()
        if (!invite.exists()) throw CircleError.CodeNotFound
        val circleId = invite.child(FIELD_CIRCLE_ID).value as? String ?: throw CircleError.CodeNotFound
        val band = invite.child(FIELD_BAND_ID).value as? String ?: throw CircleError.CodeNotFound
        val createdAt = invite.child(FIELD_CREATED_AT).getValue(Long::class.java) ?: 0L
        // The rules decide by the server's clock; this only saves a pointless
        // write, so with no offset to correct the phone's clock it is skipped.
        val now = serverNowOrNull()
        if (now != null && createdAt + InviteCode.TTL_MS <= now) throw CircleError.CodeExpired

        if (root.child(NODE_USER_CIRCLES).child(uid).child(circleId).readOnce().exists()) {
            throw CircleError.AlreadyMember
        }
        // Shared with this Circle's wearer by joining (the join screen says
        // so). A number stored before the Safety tab's rules is not shared.
        val phone = (root.child(NODE_USERS).child(uid).child(FIELD_PHONE).readOnce().value as? String)
            ?.let(SafetyContactRules::normalizePhone)
        // The display name goes in with the member record (2026-12-12), so the
        // wearer sees it from the first moment.
        val displayName = myDisplayName(uid)

        try {
            retryOnceIfRefused {
                val count = root.child(NODE_CIRCLES).child(circleId).child(FIELD_MEMBER_COUNT)
                    .readOnce().getValue(Long::class.java) ?: throw CircleError.CodeNotFound
                if (count >= Circle.MAX_MEMBERS) throw CircleError.CircleFull
                root.updatePaths(
                    CircleWritePlan.join(
                        circleId = circleId,
                        bandId = band,
                        uid = uid,
                        currentCount = count,
                        memberRecord = memberRecord(CircleRole.GUARDIAN, inviteCode = normalized, displayName),
                        phone = phone
                    )
                )
            }
        } catch (e: CircleError.PermissionDenied) {
            // Refused twice with a fresh count: the server says the code is no
            // longer good (expired by its clock, or revoked since the read).
            throw CircleError.CodeExpired
        }

        parseCircle(circleId, root.child(NODE_CIRCLES).child(circleId).readOnce())
    }

    override suspend fun circleAlreadyJoined(code: String): Result<Circle?> = circleResult {
        val uid = requireUid()
        val normalized = InviteCode.normalize(code) ?: return@circleResult null
        val invite = root.child(NODE_INVITES).child(normalized).readOnce()
        val circleId = invite.child(FIELD_CIRCLE_ID).value as? String ?: return@circleResult null
        if (!root.child(NODE_USER_CIRCLES).child(uid).child(circleId).readOnce().exists()) {
            return@circleResult null
        }
        // A list entry left behind by a Circle that is gone, or one the
        // account was removed from, reads as "not a member".
        val circle = readCircleOrNull(circleId) ?: return@circleResult null
        if (!circle.child(NODE_MEMBERS).hasChild(uid)) return@circleResult null
        parseCircle(circleId, circle)
    }

    override suspend fun leaveCircle(circleId: String): Result<Unit> = circleResult {
        val uid = requireUid()
        retryOnceIfRefused {
            val circle = readCircleOrNull(circleId)
            if (circle == null) {
                // Already gone: tidy the account's own list and call it done.
                root.updatePaths(mapOf("$NODE_USER_CIRCLES/$uid/$circleId" to null))
                return@retryOnceIfRefused
            }
            if (!circle.child(NODE_MEMBERS).hasChild(uid)) throw CircleError.NotMember
            if (circle.child(FIELD_OWNER_UID).value == uid) throw CircleError.OwnerCannotLeave
            // Read while still a guardian: after the leave the band's
            // acknowledgements are no longer readable (deleting its own is).
            val ackDeletions = ackDeletionsOf(circle.child(FIELD_BAND_ID).value as? String, uid)
            val updates = mutableMapOf<String, Any?>()
            membershipRemovalInto(updates, circleId, circle, uid)
            root.updatePaths(updates)
            clearAcksLater(ackDeletions)
        }
    }

    // ── The account's own entries ────────────────────────────────────────────

    override suspend fun refreshMyMemberships(): Result<Unit> = circleResult(ACCOUNT_WIDE_TIMEOUT_MS) {
        val uid = requireUid()
        // Read once for every Circle; a failed read leaves the copies alone
        // rather than wiping them as if none were chosen.
        val displayName = runCatching {
            DisplayNameWritePlan.storedForm(
                root.child(NODE_USERS).child(uid).child(DisplayNameWritePlan.FIELD_DISPLAY_NAME).readOnce().value
            )
        }.onFailure { if (it is CancellationException) throw it }
        for (circleId in myCircleIds(uid)) {
            runCatching {
                val circle = readCircleOrNull(circleId)
                if (circle == null || !circle.child(NODE_MEMBERS).hasChild(uid)) {
                    root.updatePaths(mapOf("$NODE_USER_CIRCLES/$uid/$circleId" to null))
                    return@runCatching
                }
                val updates = mutableMapOf<String, Any?>(
                    "$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid/$FIELD_PHOTO_URL" to myPhotoUrl()
                )
                myName()?.let { updates["$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid/$FIELD_NAME"] = it }
                displayName.onSuccess {
                    updates["$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid/${DisplayNameWritePlan.FIELD_DISPLAY_NAME}"] = it
                }

                val role = CircleRole.fromWire(circle.child(NODE_MEMBERS).child(uid).child(FIELD_ROLE).value as? String)
                val band = circle.child(FIELD_BAND_ID).value as? String
                if (role == CircleRole.GUARDIAN && band != null) {
                    val viewerPath = "$NODE_DEVICE_VIEWERS/$band/$uid/$circleId"
                    if (!root.child(viewerPath).readOnce().exists()) updates[viewerPath] = true
                }
                root.updatePaths(updates)
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    override suspend fun removeAccountFromCircles(): Result<Unit> = circleResult(ACCOUNT_WIDE_TIMEOUT_MS) {
        val uid = requireUid()
        var firstFailure: Throwable? = null
        for (circleId in myCircleIds(uid)) {
            val circle = readCircleOrNull(circleId)
            val result = when {
                circle == null || !circle.child(NODE_MEMBERS).hasChild(uid) -> runCatching {
                    root.updatePaths(mapOf("$NODE_USER_CIRCLES/$uid/$circleId" to null))
                }
                circle.child(FIELD_OWNER_UID).value == uid -> deleteCircle(circleId)
                else -> leaveCircle(circleId)
            }
            result.exceptionOrNull()?.let {
                if (it is CancellationException) throw it
                if (firstFailure == null) firstFailure = it
            }
        }
        firstFailure?.let { throw it }
    }

    // ── Building the writes ──────────────────────────────────────────────────

    /** The member record the account writes for itself: its role and its own names and photo. */
    private fun memberRecord(role: CircleRole, inviteCode: String?, displayName: String?): Map<String, Any> =
        CircleWritePlan.memberRecord(role, ServerValue.TIMESTAMP, inviteCode, myName(), myPhotoUrl(), displayName)

    /**
     * One membership out ([CircleWritePlan.membershipRemoval]): the record,
     * the count, the list entry, the read access, the shared number and its
     * primary slot, together.
     */
    private fun membershipRemovalInto(
        updates: MutableMap<String, Any?>,
        circleId: String,
        circle: DataSnapshot,
        memberUid: String
    ) {
        updates += CircleWritePlan.membershipRemoval(
            circleId = circleId,
            bandId = circle.child(FIELD_BAND_ID).value as? String,
            currentCount = circle.child(FIELD_MEMBER_COUNT).getValue(Long::class.java) ?: 1L,
            memberUid = memberUid,
            primarySlots = primarySlotsOf(circle)
        )
    }

    /**
     * The deletes for [memberUid]'s acknowledgements on [bandId] (Batch C1,
     * decision 9: leaving or removal takes them). **Best effort:** a slow or
     * refused read (an older ruleset has no `incidentAcks`) gives none, so it
     * can never stop the leave or removal it belongs to. One left behind is
     * harmless: nobody new can read it, and the screens show "A guardian is
     * on it" for a name they cannot find.
     */
    private suspend fun ackDeletionsOf(bandId: String?, memberUid: String): Map<String, Any?> {
        if (bandId == null) return emptyMap()
        return try {
            val snapshot = withTimeoutOrNull(ACK_LOOKUP_TIMEOUT_MS) {
                root.child(IncidentAckPlan.NODE_INCIDENT_ACKS).child(bandId).readOnce()
            } ?: return emptyMap()
            IncidentAckPlan.memberDeletions(bandId, PanicRecordParser.acks(snapshot.value), memberUid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /**
     * Sends [deletions] after the membership write and does not wait for
     * them: a refusal or a lost connection there must not turn a finished
     * leave or removal into a failure. The SDK sends writes in order, so it
     * goes after the leave (a guardian may delete its own entries without
     * any grant).
     */
    private fun clearAcksLater(deletions: Map<String, Any?>) {
        if (deletions.isNotEmpty()) root.updateChildren(deletions)
    }

    /** `primaryGuardians` as stored: slot to uid. */
    private fun primarySlotsOf(circle: DataSnapshot): Map<String, String> =
        circle.child(CircleWritePlan.NODE_PRIMARY_GUARDIANS).children.mapNotNull { slot ->
            val key = slot.key ?: return@mapNotNull null
            val uid = slot.value as? String ?: return@mapNotNull null
            key to uid
        }.toMap()

    private fun revokeInto(updates: MutableMap<String, Any?>, circleId: String, circle: DataSnapshot) {
        val code = circle.child(FIELD_ACTIVE_INVITE).value as? String ?: return
        updates["$NODE_INVITES/$code"] = null
        updates["$NODE_CIRCLES/$circleId/$FIELD_ACTIVE_INVITE"] = null
        updates["$NODE_CIRCLES/$circleId/$FIELD_ACTIVE_INVITE_EXPIRES_AT"] = null
    }

    private fun circleDeletion(circleId: String, circle: DataSnapshot): Map<String, Any?> =
        CircleWritePlan.deletion(
            CircleWritePlan.Existing(
                circleId = circleId,
                ownerUid = circle.child(FIELD_OWNER_UID).value as? String,
                bandId = circle.child(FIELD_BAND_ID).value as? String,
                memberUids = circle.child(NODE_MEMBERS).children.mapNotNull { it.key },
                activeInvite = circle.child(FIELD_ACTIVE_INVITE).value as? String
            )
        )

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun parseCircle(circleId: String, snapshot: DataSnapshot): Circle {
        val owner = snapshot.child(FIELD_OWNER_UID).value as? String ?: ""
        val ownerRecord = if (owner.isEmpty()) null else snapshot.child(NODE_MEMBERS).child(owner)
        val ownerName = ownerRecord?.child(FIELD_NAME)?.value as? String
        return Circle(
            id = circleId,
            ownerUid = owner,
            ownerName = ownerName.orEmpty(),
            ownerNickname = DisplayNameWritePlan.storedForm(
                ownerRecord?.child(DisplayNameWritePlan.FIELD_DISPLAY_NAME)?.value
            ),
            inviteCode = snapshot.child(FIELD_ACTIVE_INVITE).value as? String ?: "",
            inviteExpiresAt = snapshot.child(FIELD_ACTIVE_INVITE_EXPIRES_AT).getValue(Long::class.java) ?: 0L,
            createdAt = snapshot.child(FIELD_CREATED_AT).getValue(Long::class.java) ?: 0L,
            memberCount = snapshot.child(FIELD_MEMBER_COUNT).getValue(Long::class.java)?.toInt()
                ?: snapshot.child(NODE_MEMBERS).childrenCount.toInt(),
            bandId = snapshot.child(FIELD_BAND_ID).value as? String,
            primaryUids = CircleWritePlan.primaryUids(primarySlotsOf(snapshot))
        )
    }

    /** Members from the Circle record alone; the wearer carries the Circle's band. */
    private fun parseMembers(snapshot: DataSnapshot, myUid: String): List<CircleMember> {
        val band = snapshot.child(FIELD_BAND_ID).value as? String
        val primary = CircleWritePlan.primaryUids(primarySlotsOf(snapshot)).toSet()
        return snapshot.child(NODE_MEMBERS).children.mapNotNull { child ->
            val uid = child.key ?: return@mapNotNull null
            val role = CircleRole.fromWire(child.child(FIELD_ROLE).value as? String)
            CircleMember(
                uid = uid,
                displayName = child.child(FIELD_NAME).value as? String ?: "",
                photoUrl = (child.child(FIELD_PHOTO_URL).value as? String)?.takeIf { it.isNotBlank() },
                role = role,
                deviceId = if (role == CircleRole.WEARER) band else null,
                joinedAt = child.child(FIELD_JOINED_AT).getValue(Long::class.java) ?: 0L,
                isCurrentUser = uid == myUid,
                isPrimary = role == CircleRole.GUARDIAN && uid in primary,
                nickname = DisplayNameWritePlan.storedForm(child.child(DisplayNameWritePlan.FIELD_DISPLAY_NAME).value)
            )
        }.sortedWith(
            compareByDescending<CircleMember> { it.isCurrentUser }
                .thenBy { it.role != CircleRole.WEARER }
                .thenBy { it.shownName.lowercase() }
        )
    }

    /** The Circle, if the account is its owner; [CircleError.NotAuthorized] otherwise. */
    private suspend fun requireOwnedCircle(circleId: String): DataSnapshot {
        val uid = requireUid()
        val circle = readCircleOrNull(circleId) ?: throw CircleError.NotMember
        if (circle.child(FIELD_OWNER_UID).value != uid) throw CircleError.NotAuthorized
        return circle
    }

    /** The Circle, or null when it is gone or this account may no longer read it. */
    private suspend fun readCircleOrNull(circleId: String): DataSnapshot? =
        try {
            root.child(NODE_CIRCLES).child(circleId).readOnce().takeIf { it.exists() }
        } catch (e: CircleError.PermissionDenied) {
            null
        }

    private suspend fun myCircleIds(uid: String): List<String> =
        root.child(NODE_USER_CIRCLES).child(uid).readOnce().children.mapNotNull { it.key }

    /** A code no live invite uses. 34^8 codes, so a clash is all but impossible; checked anyway. */
    private suspend fun allocateUnusedCode(): String {
        repeat(MAX_CODE_ATTEMPTS) {
            val candidate = InviteCode.generate()
            if (!root.child(NODE_INVITES).child(candidate).readOnce().exists()) return candidate
        }
        throw CircleError.Network
    }

    /**
     * Runs [block], and once more if the server refused it: a write that
     * moves `memberCount` is refused when another join or leave landed between
     * the read and the write, and the second try reads the new count.
     */
    private suspend fun retryOnceIfRefused(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CircleError.PermissionDenied) {
            block()
        }
    }

    private fun myName(): String? = auth.currentUser?.displayName?.trim()?.take(CircleWritePlan.MAX_MEMBER_NAME)

    /**
     * The account's chosen display name, read now, for a record about to be
     * written; null when none is chosen or the read fails (the Home gate's
     * refresh writes it later).
     */
    private suspend fun myDisplayName(uid: String): String? = try {
        DisplayNameWritePlan.storedForm(
            root.child(NODE_USERS).child(uid).child(DisplayNameWritePlan.FIELD_DISPLAY_NAME).readOnce().value
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The Google photo, only as an `https` link the rules accept; null otherwise. */
    private fun myPhotoUrl(): String? = auth.currentUser?.photoUrl?.toString()
        ?.takeIf { it.startsWith("https://") && it.length <= CircleWritePlan.MAX_PHOTO_URL }

    private fun requireUid(): String = auth.currentUser?.uid ?: throw CircleError.NotSignedIn

    /**
     * The server's now ([ServerTime]): the phone's clock plus the offset
     * Firebase measured on connecting. Null when the offset can't be read in
     * [OFFSET_TIMEOUT_MS], or is not a number.
     */
    private suspend fun serverNowOrNull(): Long? {
        val offset = try {
            withTimeoutOrNull(OFFSET_TIMEOUT_MS) {
                database.getReference(INFO_SERVER_TIME_OFFSET).readOnce().value
            }
        } catch (e: CircleError) {
            null
        }
        return ServerTime.estimate(clock(), offset)
    }

    private suspend fun DatabaseReference.readOnce(): DataSnapshot =
        suspendCancellableCoroutine { cont ->
            addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    if (cont.isActive) cont.resume(s)
                }

                override fun onCancelled(e: DatabaseError) {
                    if (cont.isActive) cont.resumeWithException(mapError(e))
                }
            })
        }

    private suspend fun DatabaseReference.updatePaths(updates: Map<String, Any?>): Unit =
        suspendCancellableCoroutine { cont ->
            updateChildren(updates) { error, _ ->
                if (!cont.isActive) return@updateChildren
                if (error == null) cont.resume(Unit) else cont.resumeWithException(mapError(error))
            }
        }

    /** By code, never by message (CLAUDE.md, "Firebase"). */
    private fun mapError(error: DatabaseError): CircleError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> CircleError.PermissionDenied
        else -> CircleError.Network
    }

    /**
     * Runs [block] under the write timeout and folds it into a [Result]. An
     * offline write queues rather than failing, so the timeout is what turns
     * "no network" into an answer.
     */
    private suspend fun <T> circleResult(
        timeoutMs: Long = TIMEOUT_MS,
        block: suspend () -> T
    ): Result<T> =
        try {
            val value = withTimeoutOrNull(timeoutMs) { Box(block()) } ?: throw CircleError.Network
            Result.success(value.value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: CircleError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(CircleError.Network)
        }

    /** Lets a block that returns Unit or null still tell "done" from "timed out". */
    private class Box<T>(val value: T)

    private companion object {
        const val NODE_CIRCLES = "circles"
        const val NODE_USER_CIRCLES = "userCircles"
        const val NODE_INVITES = "invites"
        const val NODE_DEVICE_VIEWERS = "deviceViewers"
        const val NODE_MEMBERS = "members"
        const val NODE_USERS = "users"

        const val FIELD_BAND = "band"
        const val FIELD_PHONE = "phone"
        const val FIELD_NAME = "name"
        const val FIELD_OWNER_UID = "ownerUid"
        const val FIELD_BAND_ID = "bandId"
        const val FIELD_CREATED_AT = "createdAt"
        const val FIELD_MEMBER_COUNT = "memberCount"
        const val FIELD_ACTIVE_INVITE = "activeInvite"
        const val FIELD_ACTIVE_INVITE_EXPIRES_AT = "activeInviteExpiresAt"
        const val FIELD_ROLE = "role"
        const val FIELD_JOINED_AT = "joinedAt"
        const val FIELD_INVITE_CODE = "inviteCode"
        const val FIELD_PHOTO_URL = "photoUrl"
        const val FIELD_CIRCLE_ID = "circleId"
        const val FIELD_CREATED_BY = "createdBy"
        const val FIELD_EXPIRES_AT = "expiresAt"

        const val MAX_CODE_ATTEMPTS = 5
        const val TIMEOUT_MS = 10_000L

        /** The acknowledgements lookup before a leave or removal; never more than this. */
        const val ACK_LOOKUP_TIMEOUT_MS = 3_000L

        /** For the calls that walk every Circle the account is in; each step keeps [TIMEOUT_MS]. */
        const val ACCOUNT_WIDE_TIMEOUT_MS = 60_000L

        /** Firebase's local estimate of server time minus phone time, in ms. */
        const val INFO_SERVER_TIME_OFFSET = ".info/serverTimeOffset"

        /** A local value, so it answers at once when it exists. */
        const val OFFSET_TIMEOUT_MS = 3_000L
    }
}
