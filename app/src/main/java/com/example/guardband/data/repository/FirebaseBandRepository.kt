package com.example.guardband.data.repository

import com.example.guardband.data.DeviceConstants
import com.example.guardband.data.model.PairedBand
import com.example.guardband.data.model.UserRole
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [BandRepository] on the Realtime Database.
 *
 * The list is the account's own band (`users/{uid}/band`, one listener) and
 * the band of each Circle it is in ([CircleRepository.observeMyCircles]),
 * handed to [BandList]. A read that fails or is refused counts as "nothing
 * there", so the list still arrives.
 *
 * Returns an empty list when no account is signed in. Nothing here logs a uid
 * or a device id.
 */
class FirebaseBandRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth,
    private val circles: CircleRepository,
    /**
     * The band's share token (feature/web-share): written after a claim, on
     * its own, best effort. Null in a build that does not wire it.
     */
    private val shareTokens: ShareTokenRepository? = null
) : BandRepository {

    private val root: DatabaseReference get() = database.reference

    override fun observeBands(): Flow<List<PairedBand>> {
        val uid = auth.currentUser?.uid ?: return flowOf(emptyList())
        val circleBands = circles.observeMyCircles().map { result ->
            result.getOrNull().orEmpty().mapNotNull { it.bandId }
        }
        return combine(ownBand(uid), circleBands) { own, watched -> BandList.of(own, watched) }
            .distinctUntilChanged()
    }

    private fun ownBand(uid: String): Flow<String?> = callbackFlow {
        val ref = root.child(NODE_USERS).child(uid).child(FIELD_BAND)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot.value as? String)
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(null)
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    /**
     * One multi-path write, so a pairing cannot half-land: the claim, the
     * account's band and role, the account's contacts copied onto the band
     * ([ContactWritePlan.pairingPaths]; off the old band, if any), **the new
     * band's Circle** and, when another band is replaced, **the old band's
     * Circle deleted** with every entry it gave ([CircleWritePlan],
     * 2026-12-10: one Circle per band, so its guardians must be invited
     * again; the pair step asks first). RTDBS-RULES.md accepts
     * `users/{uid}/band` only for a band the account owns in the same write,
     * `ownerUid` only once (which is why an already-owned band skips that
     * path), and a Circle only while absent (which is why re-pairing the same
     * band leaves its Circle alone).
     */
    override suspend fun claimBand(deviceId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(BandError.NotSignedIn)
        if (deviceId == DeviceConstants.DEFAULT_DEVICE_ID || deviceId == uid) {
            return Result.failure(BandError.NotAvailable)
        }
        val claimed = claim(uid, deviceId)
        // The share token (feature/web-share, 2026-12-12) on its own write
        // after the claim, never in it: a ruleset without shareToken refuses
        // it, and inside the claim it would fail the pairing whole. Bounded,
        // and its outcome ignored: the Home gate's ensure step and the
        // Tracking link retry it.
        if (claimed.isSuccess) {
            withTimeoutOrNull(SHARE_TOKEN_TIMEOUT_MS) { shareTokens?.ensureShareToken() }
        }
        return claimed
    }

    private suspend fun claim(uid: String, deviceId: String): Result<Unit> {
        return try {
            withTimeoutOrNull(WRITE_TIMEOUT_MS) {
                val ownerRef = root.child(NODE_DEVICES).child(deviceId).child(FIELD_OWNER_UID)
                // Readable while unclaimed or by its owner; refused means someone else's.
                val currentOwner = try {
                    ownerRef.readOnce().value as? String
                } catch (e: BandError.PermissionDenied) {
                    throw BandError.AlreadyClaimed
                }
                if (currentOwner != null && currentOwner != uid) throw BandError.AlreadyClaimed

                // The account's contacts go onto the band in the same write,
                // picked as every contact write picks them, and leave the band
                // it wore before (2026-12-09).
                val user = root.child(NODE_USERS).child(uid).readOnce()
                val contacts = ContactFields.fromSnapshot(user.child(ContactFields.NODE_EMERGENCY_CONTACTS))
                val oldBand = user.child(FIELD_BAND).value as? String
                val profileName = user.child(FIELD_NAME).value as? String

                val updates = mutableMapOf<String, Any?>(
                    "$NODE_USERS/$uid/$FIELD_BAND" to deviceId,
                    "$NODE_USERS/$uid/$FIELD_ROLE" to UserRole.WEARER.wire,
                    // The 10 Nov to 5 Dec shape; nothing reads it any more.
                    "$NODE_USERS/$uid/$FIELD_LEGACY_BANDS" to null
                )
                if (currentOwner == null) updates["$NODE_DEVICES/$deviceId/$FIELD_OWNER_UID"] = uid
                updates += ContactWritePlan.pairingPaths(deviceId, oldBand, contacts, profileName, ServerValue.TIMESTAMP)
                if (oldBand != null && oldBand != deviceId) oldCircleDeletionInto(updates, uid, oldBand)
                if (needsCircle(uid, deviceId, currentOwner)) {
                    updates += CircleWritePlan.creation(
                        deviceId, uid, myName(), myPhotoUrl(), ServerValue.TIMESTAMP,
                        DisplayNameWritePlan.storedForm(user.child(DisplayNameWritePlan.FIELD_DISPLAY_NAME).value)
                    )
                }
                root.updatePaths(updates)
                Result.success(Unit)
            } ?: Result.failure(BandError.Network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BandError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(BandError.Network)
        }
    }

    override suspend fun removeOwnBandRecords(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(BandError.NotSignedIn)
        return try {
            withTimeoutOrNull(WRITE_TIMEOUT_MS) {
                val band = root.child(NODE_USERS).child(uid).child(FIELD_BAND).readOnce().value as? String
                    ?: return@withTimeoutOrNull Result.success(Unit)
                val updates = mutableMapOf<String, Any?>()
                // Both readable by the band's owner. Deleted entry by entry:
                // the rules grant writes per status and per grant, not on the
                // parent nodes.
                for (status in root.child(NODE_INCIDENT_STATUS).child(band).readOnce().children) {
                    val seq = status.key ?: continue
                    updates["$NODE_INCIDENT_STATUS/$band/$seq"] = null
                }
                // The guardians' acknowledgements (Batch C1), entry by entry
                // too. Best effort: a refused read (a ruleset without
                // incidentAcks) adds nothing, so it cannot stop Delete account.
                updates += ackDeletionsOf(band)
                for (viewer in root.child(NODE_DEVICE_VIEWERS).child(band).readOnce().children) {
                    val viewerUid = viewer.key ?: continue
                    for (grant in viewer.children) {
                        val circleId = grant.key ?: continue
                        updates["$NODE_DEVICE_VIEWERS/$band/$viewerUid/$circleId"] = null
                    }
                }
                if (updates.isNotEmpty()) root.updatePaths(updates)
                Result.success(Unit)
            } ?: Result.failure(BandError.Network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BandError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(BandError.Network)
        }
    }

    override suspend fun wipeOwnBandReports(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(BandError.NotSignedIn)
        return try {
            withTimeoutOrNull(WRITE_TIMEOUT_MS) {
                val band = root.child(NODE_USERS).child(uid).child(FIELD_BAND).readOnce().value as? String
                    ?: return@withTimeoutOrNull Result.success(Unit)
                // The share token first (feature/web-share, 2026-12-12): its
                // removal ends the band's right to write its live page. On its
                // own and best effort, never in the wipe below, because a
                // ruleset without shareToken refuses it and would refuse the
                // whole wipe with it. The page's data turns unreadable within
                // 2 hours anyway (docs/web-share.md).
                try {
                    withTimeoutOrNull(SHARE_TOKEN_TIMEOUT_MS) {
                        root.updatePaths(mapOf(ShareToken.path(band) to null))
                    }
                } catch (e: BandError) {
                    // Refused or offline: the wipe still runs.
                }
                root.updatePaths(
                    mapOf(
                        "$NODE_DEVICES/$band/$FIELD_LATEST" to null,
                        "$NODE_DEVICES/$band/$FIELD_HISTORY" to null,
                        ContactWritePlan.bandPath(band) to null,
                        "$NODE_USERS/$uid/$FIELD_BAND" to null
                    )
                )
                Result.success(Unit)
            } ?: Result.failure(BandError.Network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BandError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(BandError.Network)
        }
    }

    /**
     * The replaced band's Circle, if this account owns one there: deleted
     * with its members' list entries, their read access and its invite. The
     * band's owner may read it, absent or not.
     */
    private suspend fun oldCircleDeletionInto(updates: MutableMap<String, Any?>, uid: String, oldBand: String) {
        val circle = root.child(CircleWritePlan.NODE_CIRCLES).child(oldBand).readOnce()
        if (!circle.exists() || circle.child(CircleWritePlan.FIELD_OWNER_UID).value != uid) return
        updates += CircleWritePlan.deletion(
            CircleWritePlan.Existing(
                circleId = oldBand,
                ownerUid = uid,
                bandId = circle.child(CircleWritePlan.FIELD_BAND_ID).value as? String,
                memberUids = circle.child(CircleWritePlan.NODE_MEMBERS).children.mapNotNull { it.key },
                activeInvite = circle.child(CircleWritePlan.FIELD_ACTIVE_INVITE).value as? String
            )
        )
    }

    /**
     * Whether the claim should make [deviceId]'s Circle: always for a band
     * claimed now; for one the account already owns, only when it is absent.
     * A read that fails makes none, so the claim still lands; the Home gate
     * makes it on the next open ([CircleRepository.ensureOwnCircle]).
     */
    private suspend fun needsCircle(uid: String, deviceId: String, currentOwner: String?): Boolean {
        if (currentOwner == null) return true
        if (currentOwner != uid) return false
        val existing = try {
            root.child(CircleWritePlan.NODE_CIRCLES).child(deviceId).readOnce()
        } catch (e: BandError) {
            return false
        }
        return !existing.exists()
    }

    private fun myName(): String? = auth.currentUser?.displayName

    private fun myPhotoUrl(): String? = auth.currentUser?.photoUrl?.toString()

    private suspend fun ackDeletionsOf(band: String): Map<String, Any?> =
        try {
            val acks = root.child(IncidentAckPlan.NODE_INCIDENT_ACKS).child(band).readOnce()
            IncidentAckPlan.allDeletions(band, PanicRecordParser.acks(acks.value))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyMap()
        }

    private suspend fun DatabaseReference.readOnce(): DataSnapshot =
        suspendCancellableCoroutine { cont ->
            addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    if (cont.isActive) cont.resume(s)
                }

                override fun onCancelled(e: DatabaseError) {
                    if (cont.isActive) cont.resumeWithException(bandErrorOf(e))
                }
            })
        }

    private suspend fun DatabaseReference.updatePaths(updates: Map<String, Any?>): Unit =
        suspendCancellableCoroutine { cont ->
            updateChildren(updates) { error, _ ->
                if (!cont.isActive) return@updateChildren
                if (error == null) cont.resume(Unit) else cont.resumeWithException(bandErrorOf(error))
            }
        }

    /** By code, never by message (CLAUDE.md, "Firebase"). */
    private fun bandErrorOf(error: DatabaseError): BandError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> BandError.PermissionDenied
        else -> BandError.Network
    }

    private companion object {
        const val NODE_USERS = "users"
        const val NODE_DEVICES = "devices"
        const val NODE_DEVICE_VIEWERS = "deviceViewers"
        const val NODE_INCIDENT_STATUS = "incidentStatus"
        const val FIELD_BAND = "band"
        const val FIELD_NAME = "name"
        const val FIELD_LEGACY_BANDS = "bands"
        const val FIELD_ROLE = "role"
        const val FIELD_OWNER_UID = "ownerUid"
        const val FIELD_LATEST = "latest"
        const val FIELD_HISTORY = "history"
        const val WRITE_TIMEOUT_MS = 10_000L
        const val SHARE_TOKEN_TIMEOUT_MS = 3_000L
    }
}
