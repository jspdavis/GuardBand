package com.example.guardband.data.repository

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.model.ProfileState
import com.example.guardband.data.model.User
import com.example.guardband.data.model.UserRole
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [UserProfileRepository] on the Realtime Database at `users/{uid}`.
 *
 * Writes use [DatabaseReference.updateChildren], never `setValue` on
 * `users/{uid}`: the node now also holds `emergency_contacts`, and replacing it
 * would delete every contact the user has. The one exception is
 * [markDeletionPending], where deleting everything is the point. The uid is
 * the key, so it is not duplicated inside the record.
 *
 * Failures are mapped by [DatabaseError.getCode] through
 * [FirebaseDatabaseErrorMapper] - see its KDoc for why the listener forms are
 * used instead of `.await()`. A database error has no auth error code, so the
 * mapping is into [AuthError]'s vocabulary rather than out of a Firebase one.
 *
 * Proposed Security Rules for this path are in the Prompt 10 report; they are
 * not deployed yet, so a write only succeeds while the rules are permissive.
 *
 * Nothing here logs: not a uid, not an email, not a contact's phone number.
 */
class FirebaseUserProfileRepository(
    private val database: FirebaseDatabase
) : UserProfileRepository {

    override suspend fun saveProfile(
        uid: String,
        name: String,
        email: String
    ): Result<Unit> = profileResult {
        userRef(uid).update(
            mapOf(
                FIELD_NAME to name,
                FIELD_EMAIL to email
            )
        )
    }

    override suspend fun updatePhotoUrl(uid: String, photoUrl: String?): Result<Unit> =
        profileResult {
            userRef(uid).update(mapOf(FIELD_PHOTO_URL to photoUrl))
        }

    override suspend fun fetchProfile(uid: String): Result<User?> = profileResult {
        val snapshot = userRef(uid).readOnce()
        if (!snapshot.exists()) {
            null
        } else {
            User(
                id = uid,
                name = snapshot.child(FIELD_NAME).value?.toString().orEmpty(),
                email = snapshot.child(FIELD_EMAIL).value?.toString().orEmpty(),
                photoUrl = snapshot.child(FIELD_PHOTO_URL).value?.toString()?.takeIf { it.isNotBlank() },
                displayName = DisplayNameWritePlan.storedForm(
                    snapshot.child(DisplayNameWritePlan.FIELD_DISPLAY_NAME).value
                )
            )
        }
    }

    override suspend fun profileState(uid: String): Result<ProfileState> = profileResult {
        val snapshot = userRef(uid).readOnce()
        when {
            !snapshot.exists() -> ProfileState.ABSENT
            snapshot.child(FIELD_DELETION_PENDING).value == true -> ProfileState.DELETION_PENDING
            else -> ProfileState.PRESENT
        }
    }

    override suspend fun finalizeSignUp(
        uid: String,
        name: String,
        email: String,
        ownPhone: String,
        contacts: List<EmergencyContact>,
        consentVersion: String
    ): Result<Unit> = profileResult {
        val contactsRef = userRef(uid).child(ContactFields.NODE_EMERGENCY_CONTACTS)

        // Built against the root with absolute paths, which is what makes the
        // whole thing one commit. Note the per-contact paths: writing the
        // emergency_contacts parent as a map would replace that subtree, which
        // is harmless on a new account but a trap if this is ever reused.
        val updates = mutableMapOf<String, Any?>(
            "$NODE_USERS/$uid/$FIELD_NAME"  to name,
            "$NODE_USERS/$uid/$FIELD_EMAIL" to email,
            "$NODE_USERS/$uid/$FIELD_PHONE" to ownPhone
        )
        updates += consentUpdates(uid, consentVersion)

        contacts.forEach { contact ->
            // ownPhone passed so a contact whose phone matches the user's own
            // is refused before any commit (REQ-PHONE-04).
            val stored = ContactFields.validated(contact, ownPhone)
            val key = contactsRef.push().key ?: throw AuthError.Unknown(null)
            val path = "$NODE_USERS/$uid/${ContactFields.NODE_EMERGENCY_CONTACTS}/$key"
            updates[path] = ContactFields.toFieldMap(stored)
        }

        database.reference.update(updates)
    }

    /** An accepted record, or null for no node at all or one that is not `accepted: true`. */
    override suspend fun consentRecord(uid: String): Result<ConsentRecord?> = profileResult {
        val snapshot = userRef(uid).child(NODE_CONSENT).readOnce()
        if (snapshot.child(FIELD_CONSENT_ACCEPTED).value == true) {
            ConsentRecord(version = snapshot.child(FIELD_CONSENT_VERSION).value?.toString().orEmpty())
        } else {
            null
        }
    }

    override suspend fun role(uid: String): Result<UserRole?> = profileResult {
        UserRole.fromWire(userRef(uid).child(FIELD_ROLE).readOnce().value as? String)
    }

    override suspend fun ownBand(uid: String): Result<String?> = profileResult {
        (userRef(uid).child(FIELD_BAND).readOnce().value as? String)?.takeIf { it.isNotBlank() }
    }

    /** Merges `role` only, like [saveProfile]. */
    override suspend fun saveRole(uid: String, role: UserRole): Result<Unit> = profileResult {
        userRef(uid).update(mapOf(FIELD_ROLE to role.wire))
    }

    /**
     * The consent paths of [finalizeSignUp] on their own, against the root
     * like that write, so the late record and the sign-up one cannot differ.
     */
    override suspend fun recordConsent(uid: String, consentVersion: String): Result<Unit> =
        profileResult {
            database.reference.update(consentUpdates(uid, consentVersion))
        }

    /**
     * The three consent paths, absolute from the root: `accepted`, the
     * version and a server timestamp. The one place a consent record is
     * spelled out, shared by [finalizeSignUp] and [recordConsent]. All three
     * go together, because the rules refuse a consent node missing any.
     */
    private fun consentUpdates(uid: String, consentVersion: String): Map<String, Any?> = mapOf(
        "$NODE_USERS/$uid/$NODE_CONSENT/$FIELD_CONSENT_ACCEPTED" to true,
        "$NODE_USERS/$uid/$NODE_CONSENT/$FIELD_CONSENT_VERSION" to consentVersion,
        // Server time, not the handset's: a device clock can be wrong or
        // deliberately set, and this is the field that says when the user
        // actually agreed.
        "$NODE_USERS/$uid/$NODE_CONSENT/$FIELD_CONSENT_AT" to ServerValue.TIMESTAMP
    )

    /**
     * A `setValue` on `users/{uid}`, deliberately: the one place a replace of
     * the whole record is wanted. Everywhere else writes merge.
     */
    override suspend fun markDeletionPending(uid: String, keepBand: String?): Result<Unit> = profileResult {
        val marker = mutableMapOf<String, Any?>(FIELD_DELETION_PENDING to true)
        keepBand?.let { marker[FIELD_BAND] = it }
        userRef(uid).replace(marker)
    }

    // ── Plumbing ──────────────────────────────────────────────────────────────

    private fun userRef(uid: String): DatabaseReference =
        database.getReference(NODE_USERS).child(uid)

    /** [DatabaseReference.updateChildren], suspending, with the error code kept. */
    private suspend fun DatabaseReference.update(values: Map<String, Any?>): Unit =
        suspendCancellableCoroutine { continuation ->
            updateChildren(values) { error, _ ->
                if (!continuation.isActive) return@updateChildren
                if (error == null) {
                    continuation.resume(Unit)
                } else {
                    continuation.resumeWithException(
                        FirebaseDatabaseErrorMapper.mapToAuthError(error)
                    )
                }
            }
        }

    /** [DatabaseReference.setValue], suspending, with the error code kept. */
    private suspend fun DatabaseReference.replace(value: Map<String, Any?>): Unit =
        suspendCancellableCoroutine { continuation ->
            setValue(value) { error, _ ->
                if (!continuation.isActive) return@setValue
                if (error == null) {
                    continuation.resume(Unit)
                } else {
                    continuation.resumeWithException(
                        FirebaseDatabaseErrorMapper.mapToAuthError(error)
                    )
                }
            }
        }

    /** One-shot read, suspending, with the error code kept. */
    private suspend fun DatabaseReference.readOnce(): DataSnapshot =
        suspendCancellableCoroutine { continuation ->
            addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (continuation.isActive) continuation.resume(snapshot)
                }

                override fun onCancelled(error: DatabaseError) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            FirebaseDatabaseErrorMapper.mapToAuthError(error)
                        )
                    }
                }
            })
        }

    /**
     * Runs [block] and maps anything it throws to an [AuthError].
     *
     * A [ContactError.Validation] from [ContactFields] is folded into
     * [AuthError.Unknown]: it can only come from [finalizeSignUp], whose
     * caller validated the same fields first, so reaching it means a bug rather
     * than something to word for the user.
     */
    private inline fun <T> profileResult(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(FirebaseAuthErrorMapper.map(e))
        }

    private companion object {
        const val NODE_USERS = "users"
        const val FIELD_NAME = "name"
        const val FIELD_EMAIL = "email"
        const val FIELD_PHOTO_URL = "photoUrl"
        const val FIELD_ROLE = "role"

        /** The band the account wears; written only by [FirebaseBandRepository.claimBand]. */
        const val FIELD_BAND = "band"
        const val NODE_CONSENT = "consent"
        const val FIELD_CONSENT_ACCEPTED = "accepted"
        const val FIELD_CONSENT_VERSION = "version"
        const val FIELD_CONSENT_AT = "acceptedAt"

        /** The marker a half-finished deletion leaves - see [markDeletionPending]. */
        const val FIELD_DELETION_PENDING = "deletion_pending"

        /** The user's own phone in E.164, written at sign-up for the self-phone check. */
        const val FIELD_PHONE = "phone"
    }
}
