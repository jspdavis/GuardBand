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
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [CircleRepository] backed by Firebase Realtime Database.
 *
 * Paths used (see RTDBS-RULES.md):
 *   circles/{circleId}                  — Circle metadata + members/{uid}
 *   user_circles/{uid}/{circleId}       — user's Circle index
 *   circle_invites/{code}               — invite code lookup -> { circle_id, expires_at }
 *   user_peers/{uid}/{peerUid}          — shared circleId authorization index
 *   users/{uid}/name, /photoUrl, /bands — existing user profile & paired band
 *
 * Nothing here logs a uid, name, invite code, or location.
 */
class FirebaseCircleRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : CircleRepository {

    override fun observeMyCircles(): Flow<Result<List<Circle>>> {
        val uid = auth.currentUser?.uid ?: return flowOf(Result.success(emptyList()))
        return callbackFlow {
            val userCirclesRef = database.reference.child(NODE_USER_CIRCLES).child(uid)
            val circleListeners = mutableMapOf<String, Pair<DatabaseReference, ValueEventListener>>()
            val circleMap = linkedMapOf<String, Circle>()
            var knownCircleIds: List<String>? = null

            fun emitCurrent() {
                val ids = knownCircleIds ?: return
                val ordered = ids.mapNotNull { circleMap[it] }
                    .sortedWith(compareBy<Circle> { it.createdAt }.thenBy { it.name.lowercase() })
                trySend(Result.success(ordered))
            }

            fun syncCircleListeners(ids: List<String>) {
                val wanted = ids.toSet()
                val existing = circleListeners.iterator()
                while (existing.hasNext()) {
                    val (cid, pair) = existing.next()
                    if (cid !in wanted) {
                        pair.first.removeEventListener(pair.second)
                        circleMap.remove(cid)
                        existing.remove()
                    }
                }
                for (cid in ids) {
                    if (cid in circleListeners) continue
                    val ref = database.reference.child(NODE_CIRCLES).child(cid)
                    val listener = object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            if (!snapshot.exists() || !snapshot.child(NODE_MEMBERS).hasChild(uid)) {
                                circleMap.remove(cid)
                            } else {
                                circleMap[cid] = parseCircle(cid, snapshot)
                            }
                            emitCurrent()
                        }

                        override fun onCancelled(error: DatabaseError) {
                            // If removed from the Circle, drop it cleanly.
                            circleMap.remove(cid)
                            emitCurrent()
                        }
                    }
                    ref.addValueEventListener(listener)
                    circleListeners[cid] = ref to listener
                }
                if (ids.isEmpty()) emitCurrent()
            }

            val indexListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val ids = snapshot.children.mapNotNull { it.key }
                    knownCircleIds = ids
                    syncCircleListeners(ids)
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(Result.failure(mapError(error)))
                }
            }

            userCirclesRef.addValueEventListener(indexListener)
            awaitClose {
                userCirclesRef.removeEventListener(indexListener)
                circleListeners.values.forEach { (ref, l) -> ref.removeEventListener(l) }
                circleListeners.clear()
            }
        }.distinctUntilChanged()
    }

    override fun observeCircleMembers(circleId: String): Flow<Result<List<CircleMember>>> {
        val myUid = auth.currentUser?.uid ?: return flowOf(Result.failure(CircleError.NotSignedIn))
        if (circleId.isBlank()) return flowOf(Result.success(emptyList()))

        return callbackFlow {
            val membersRef = database.reference
                .child(NODE_CIRCLES)
                .child(circleId)
                .child(NODE_MEMBERS)

            val profileListeners = mutableMapOf<String, List<Pair<DatabaseReference, ValueEventListener>>>()
            val memberMeta = linkedMapOf<String, MemberMeta>()
            val memberProfiles = mutableMapOf<String, MemberProfile>()

            fun emitMembers() {
                if (myUid !in memberMeta) {
                    trySend(Result.failure(CircleError.NotMember))
                    return
                }
                val list = memberMeta.entries.map { (uid, meta) ->
                    val profile = memberProfiles[uid] ?: MemberProfile()
                    CircleMember(
                        uid = uid,
                        displayName = profile.name,
                        photoUrl = profile.photoUrl,
                        role = meta.role,
                        deviceId = profile.deviceId,
                        joinedAt = meta.joinedAt,
                        isCurrentUser = (uid == myUid)
                    )
                }.sortedWith(
                    compareByDescending<CircleMember> { it.isCurrentUser }
                        .thenBy { it.role != CircleRole.ADMIN }
                        .thenBy { it.displayName.lowercase() }
                )
                trySend(Result.success(list))
            }

            fun syncMemberProfileListeners(uids: Set<String>) {
                val iter = profileListeners.iterator()
                while (iter.hasNext()) {
                    val (uid, pairs) = iter.next()
                    if (uid !in uids) {
                        pairs.forEach { (ref, l) -> ref.removeEventListener(l) }
                        memberProfiles.remove(uid)
                        iter.remove()
                    }
                }
                for (uid in uids) {
                    if (uid in profileListeners) continue
                    val userRef = database.reference.child(NODE_USERS).child(uid)
                    val profile = memberProfiles.getOrPut(uid) { MemberProfile() }

                    val nameRef = userRef.child(FIELD_NAME)
                    val photoRef = userRef.child(FIELD_PHOTO_URL)
                    val bandsRef = userRef.child(NODE_BANDS)

                    val nameListener = object : ValueEventListener {
                        override fun onDataChange(s: DataSnapshot) {
                            profile.name = s.value?.toString().orEmpty()
                            emitMembers()
                        }
                        override fun onCancelled(e: DatabaseError) = Unit
                    }
                    val photoListener = object : ValueEventListener {
                        override fun onDataChange(s: DataSnapshot) {
                            profile.photoUrl = s.value?.toString()?.takeIf { it.isNotBlank() }
                            emitMembers()
                        }
                        override fun onCancelled(e: DatabaseError) = Unit
                    }
                    val bandsListener = object : ValueEventListener {
                        override fun onDataChange(s: DataSnapshot) {
                            profile.deviceId = s.children.firstOrNull()?.key
                            emitMembers()
                        }
                        override fun onCancelled(e: DatabaseError) = Unit
                    }

                    nameRef.addValueEventListener(nameListener)
                    photoRef.addValueEventListener(photoListener)
                    bandsRef.addValueEventListener(bandsListener)
                    profileListeners[uid] = listOf(
                        nameRef to nameListener,
                        photoRef to photoListener,
                        bandsRef to bandsListener
                    )
                }
            }

            val membersListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!snapshot.exists() || !snapshot.hasChild(myUid)) {
                        memberMeta.clear()
                        syncMemberProfileListeners(emptySet())
                        trySend(Result.failure(CircleError.NotMember))
                        return
                    }
                    memberMeta.clear()
                    for (child in snapshot.children) {
                        val uid = child.key ?: continue
                        val role = CircleRole.fromWire(child.child(FIELD_ROLE).value?.toString())
                        val joinedAt = child.child(FIELD_JOINED_AT).getValue(Long::class.java) ?: 0L
                        memberMeta[uid] = MemberMeta(role = role, joinedAt = joinedAt)
                    }
                    val uids = memberMeta.keys.toSet()
                    launch { ensurePeerLinks(circleId, myUid, uids) }
                    syncMemberProfileListeners(uids)
                    emitMembers()
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(Result.failure(mapError(error)))
                }
            }

            membersRef.addValueEventListener(membersListener)
            awaitClose {
                membersRef.removeEventListener(membersListener)
                profileListeners.values.flatten().forEach { (ref, l) -> ref.removeEventListener(l) }
                profileListeners.clear()
            }
        }.distinctUntilChanged()
    }

    override suspend fun createCircle(name: String): Result<Circle> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val trimmed = name.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LENGTH) {
                throw CircleError.InvalidName
            }
            val circleId = database.reference.child(NODE_CIRCLES).push().key
                ?: throw CircleError.Network
            val code = allocateUniqueInviteCode()
            val now = System.currentTimeMillis()
            val expiresAt = now + INVITE_TTL_MS

            val circleRecord = mapOf(
                FIELD_NAME to trimmed,
                FIELD_OWNER_UID to uid,
                FIELD_INVITE_CODE to code,
                FIELD_INVITE_EXPIRES_AT to expiresAt,
                FIELD_CREATED_AT to ServerValue.TIMESTAMP,
                NODE_MEMBERS to mapOf(
                    uid to mapOf(
                        FIELD_ROLE to ROLE_ADMIN,
                        FIELD_JOINED_AT to ServerValue.TIMESTAMP
                    )
                )
            )
            val inviteRecord = mapOf(
                FIELD_CIRCLE_ID to circleId,
                FIELD_CREATED_BY to uid,
                FIELD_CREATED_AT to ServerValue.TIMESTAMP,
                FIELD_EXPIRES_AT to expiresAt
            )
            val updates = mapOf<String, Any?>(
                "$NODE_CIRCLES/$circleId" to circleRecord,
                "$NODE_USER_CIRCLES/$uid/$circleId" to true,
                "$NODE_CIRCLE_INVITES/$code" to inviteRecord
            )
            database.reference.updatePaths(updates)

            Circle(
                id = circleId,
                name = trimmed,
                ownerUid = uid,
                inviteCode = code,
                inviteExpiresAt = expiresAt,
                createdAt = now,
                memberCount = 1
            )
        } ?: throw CircleError.Network
    }

    override suspend fun joinCircleByCode(code: String): Result<Circle> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val normalized = code.trim().uppercase()
            if (normalized.length != CODE_LENGTH) throw CircleError.CodeNotFound

            val inviteSnap = database.reference
                .child(NODE_CIRCLE_INVITES)
                .child(normalized)
                .readOnce()
            if (!inviteSnap.exists()) throw CircleError.CodeNotFound

            val expiresAt = inviteSnap.child(FIELD_EXPIRES_AT).getValue(Long::class.java) ?: 0L
            if (System.currentTimeMillis() > expiresAt) throw CircleError.CodeExpired

            val circleId = inviteSnap.child(FIELD_CIRCLE_ID).value?.toString()
                ?.takeIf { it.isNotBlank() } ?: throw CircleError.CodeNotFound

            val existingMembership = database.reference
                .child(NODE_USER_CIRCLES)
                .child(uid)
                .child(circleId)
                .readOnce()
            if (existingMembership.exists()) throw CircleError.AlreadyMember

            val memberRecord = mapOf(
                FIELD_ROLE to ROLE_MEMBER,
                FIELD_JOINED_AT to ServerValue.TIMESTAMP,
                FIELD_INVITE_CODE to normalized
            )
            val joinUpdates = mapOf<String, Any?>(
                "$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid" to memberRecord,
                "$NODE_USER_CIRCLES/$uid/$circleId" to true
            )
            database.reference.updatePaths(joinUpdates)

            // Now authorized as a member: fetch Circle details and link peer read permissions.
            val circleSnap = database.reference.child(NODE_CIRCLES).child(circleId).readOnce()
            val memberUids = circleSnap.child(NODE_MEMBERS).children.mapNotNull { it.key }.toSet()
            ensurePeerLinks(circleId, uid, memberUids)
            parseCircle(circleId, circleSnap)
        } ?: throw CircleError.Network
    }

    override suspend fun renameCircle(circleId: String, newName: String): Result<Unit> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val trimmed = newName.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_NAME_LENGTH) {
                throw CircleError.InvalidName
            }
            val circleSnap = database.reference.child(NODE_CIRCLES).child(circleId).readOnce()
            if (!circleSnap.exists()) throw CircleError.NotMember
            val ownerUid = circleSnap.child(FIELD_OWNER_UID).value?.toString()
            if (ownerUid != uid) throw CircleError.NotAuthorized

            database.reference.updatePaths(
                mapOf("$NODE_CIRCLES/$circleId/$FIELD_NAME" to trimmed)
            )
        } ?: throw CircleError.Network
    }

    override suspend fun regenerateInviteCode(circleId: String): Result<String> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val circleSnap = database.reference.child(NODE_CIRCLES).child(circleId).readOnce()
            if (!circleSnap.exists()) throw CircleError.NotMember
            val ownerUid = circleSnap.child(FIELD_OWNER_UID).value?.toString()
            if (ownerUid != uid) throw CircleError.NotAuthorized

            val oldCode = circleSnap.child(FIELD_INVITE_CODE).value?.toString().orEmpty()
            val newCode = allocateUniqueInviteCode()
            val expiresAt = System.currentTimeMillis() + INVITE_TTL_MS

            val updates = mutableMapOf<String, Any?>(
                "$NODE_CIRCLES/$circleId/$FIELD_INVITE_CODE" to newCode,
                "$NODE_CIRCLES/$circleId/$FIELD_INVITE_EXPIRES_AT" to expiresAt,
                "$NODE_CIRCLE_INVITES/$newCode/$FIELD_CIRCLE_ID" to circleId,
                "$NODE_CIRCLE_INVITES/$newCode/$FIELD_CREATED_BY" to uid,
                "$NODE_CIRCLE_INVITES/$newCode/$FIELD_CREATED_AT" to ServerValue.TIMESTAMP,
                "$NODE_CIRCLE_INVITES/$newCode/$FIELD_EXPIRES_AT" to expiresAt
            )
            if (oldCode.isNotBlank() && oldCode != newCode) {
                updates["$NODE_CIRCLE_INVITES/$oldCode"] = null
            }
            database.reference.updatePaths(updates)
            newCode
        } ?: throw CircleError.Network
    }

    override suspend fun removeMember(circleId: String, memberUid: String): Result<Unit> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val circleSnap = database.reference.child(NODE_CIRCLES).child(circleId).readOnce()
            if (!circleSnap.exists()) throw CircleError.NotMember
            val ownerUid = circleSnap.child(FIELD_OWNER_UID).value?.toString()
            if (ownerUid != uid || memberUid == uid) throw CircleError.NotAuthorized

            val allMembers = circleSnap.child(NODE_MEMBERS).children.mapNotNull { it.key }
            val updates = mapOf<String, Any?>(
                "$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$memberUid" to null,
                "$NODE_USER_CIRCLES/$memberUid/$circleId" to null
            )
            database.reference.updatePaths(updates)

            // Best-effort peer index cleanup (rules already revoke access immediately).
            cleanupPeerLinks(circleId, memberUid, allMembers.filter { it != memberUid })
        } ?: throw CircleError.Network
    }

    override suspend fun leaveCircle(circleId: String): Result<Unit> = circleResult {
        withTimeoutOrNull(TIMEOUT_MS) {
            val uid = requireUid()
            val circleSnap = database.reference.child(NODE_CIRCLES).child(circleId).readOnce()
            if (!circleSnap.exists() || !circleSnap.child(NODE_MEMBERS).hasChild(uid)) {
                throw CircleError.NotMember
            }

            val ownerUid = circleSnap.child(FIELD_OWNER_UID).value?.toString()
            val inviteCode = circleSnap.child(FIELD_INVITE_CODE).value?.toString().orEmpty()
            val remaining = circleSnap.child(NODE_MEMBERS).children
                .mapNotNull { snap ->
                    val key = snap.key ?: return@mapNotNull null
                    if (key == uid) return@mapNotNull null
                    key to (snap.child(FIELD_JOINED_AT).getValue(Long::class.java) ?: 0L)
                }
                .sortedBy { it.second }

            val updates = mutableMapOf<String, Any?>(
                "$NODE_USER_CIRCLES/$uid/$circleId" to null
            )

            if (remaining.isEmpty()) {
                updates["$NODE_CIRCLES/$circleId"] = null
                if (inviteCode.isNotBlank()) {
                    updates["$NODE_CIRCLE_INVITES/$inviteCode"] = null
                }
            } else {
                updates["$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$uid"] = null
                if (ownerUid == uid) {
                    val nextOwner = remaining.first().first
                    updates["$NODE_CIRCLES/$circleId/$FIELD_OWNER_UID"] = nextOwner
                    updates["$NODE_CIRCLES/$circleId/$NODE_MEMBERS/$nextOwner/$FIELD_ROLE"] = ROLE_ADMIN
                }
            }

            database.reference.updatePaths(updates)
            cleanupPeerLinks(circleId, uid, remaining.map { it.first })
        } ?: throw CircleError.Network
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private suspend fun allocateUniqueInviteCode(): String {
        repeat(MAX_CODE_ATTEMPTS) {
            val candidate = randomCode()
            val snap = runCatching {
                database.reference.child(NODE_CIRCLE_INVITES).child(candidate).readOnce()
            }.getOrNull()
            if (snap == null || !snap.exists()) return candidate
        }
        return randomCode()
    }

    private fun randomCode(): String {
        val alphabet = ('A'..'Z') + ('2'..'9')
        return (1..CODE_LENGTH).map { alphabet.random() }.joinToString("")
    }

    private suspend fun ensurePeerLinks(circleId: String, myUid: String, memberUids: Set<String>) {
        val updates = mutableMapOf<String, Any?>()
        for (otherUid in memberUids) {
            if (otherUid == myUid) continue
            updates["$NODE_USER_PEERS/$myUid/$otherUid"] = circleId
            updates["$NODE_USER_PEERS/$otherUid/$myUid"] = circleId
        }
        if (updates.isNotEmpty()) {
            runCatching { database.reference.updatePaths(updates) }
        }
    }

    private suspend fun cleanupPeerLinks(circleId: String, leavingUid: String, otherUids: List<String>) {
        if (otherUids.isEmpty()) return
        val updates = mutableMapOf<String, Any?>()
        for (otherUid in otherUids) {
            val forward = runCatching {
                database.reference.child(NODE_USER_PEERS).child(leavingUid).child(otherUid).readOnce()
            }.getOrNull()?.value?.toString()
            if (forward == circleId) {
                updates["$NODE_USER_PEERS/$leavingUid/$otherUid"] = null
            }
            val reverse = runCatching {
                database.reference.child(NODE_USER_PEERS).child(otherUid).child(leavingUid).readOnce()
            }.getOrNull()?.value?.toString()
            if (reverse == circleId) {
                updates["$NODE_USER_PEERS/$otherUid/$leavingUid"] = null
            }
        }
        if (updates.isNotEmpty()) {
            runCatching { database.reference.updatePaths(updates) }
        }
    }

    private fun parseCircle(circleId: String, snapshot: DataSnapshot): Circle = Circle(
        id = circleId,
        name = snapshot.child(FIELD_NAME).value?.toString().orEmpty(),
        ownerUid = snapshot.child(FIELD_OWNER_UID).value?.toString().orEmpty(),
        inviteCode = snapshot.child(FIELD_INVITE_CODE).value?.toString().orEmpty(),
        inviteExpiresAt = snapshot.child(FIELD_INVITE_EXPIRES_AT).getValue(Long::class.java) ?: 0L,
        createdAt = snapshot.child(FIELD_CREATED_AT).getValue(Long::class.java) ?: 0L,
        memberCount = snapshot.child(NODE_MEMBERS).childrenCount.toInt()
    )

    private fun requireUid(): String =
        auth.currentUser?.uid ?: throw CircleError.NotSignedIn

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
                if (error == null) {
                    cont.resume(Unit)
                } else {
                    cont.resumeWithException(mapError(error))
                }
            }
        }

    private fun mapError(error: DatabaseError): CircleError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> CircleError.PermissionDenied
        else -> CircleError.Network
    }

    private inline fun <T> circleResult(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: CircleError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(CircleError.Network)
        }

    private data class MemberMeta(val role: CircleRole, val joinedAt: Long)
    private class MemberProfile(
        var name: String = "",
        var photoUrl: String? = null,
        var deviceId: String? = null
    )

    private companion object {
        const val NODE_CIRCLES = "circles"
        const val NODE_USER_CIRCLES = "user_circles"
        const val NODE_CIRCLE_INVITES = "circle_invites"
        const val NODE_USER_PEERS = "user_peers"
        const val NODE_MEMBERS = "members"
        const val NODE_USERS = "users"
        const val NODE_BANDS = "bands"

        const val FIELD_NAME = "name"
        const val FIELD_OWNER_UID = "owner_uid"
        const val FIELD_INVITE_CODE = "invite_code"
        const val FIELD_INVITE_EXPIRES_AT = "invite_expires_at"
        const val FIELD_CREATED_AT = "created_at"
        const val FIELD_CREATED_BY = "created_by"
        const val FIELD_CIRCLE_ID = "circle_id"
        const val FIELD_EXPIRES_AT = "expires_at"
        const val FIELD_ROLE = "role"
        const val FIELD_JOINED_AT = "joined_at"
        const val FIELD_PHOTO_URL = "photoUrl"

        const val ROLE_ADMIN = "admin"
        const val ROLE_MEMBER = "member"

        const val CODE_LENGTH = 6
        const val MAX_CODE_ATTEMPTS = 5
        const val MAX_NAME_LENGTH = 60
        const val INVITE_TTL_MS = 24 * 60 * 60 * 1000L // 24 hours
        const val TIMEOUT_MS = 10_000L
    }
}
