package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [ContactRepository] on the Realtime Database at
 * `users/{uid}/emergency_contacts/{pushId}`.
 *
 * The uid comes from the live session on every call, never from a parameter, so
 * no caller can write into another user's record.
 *
 * **Every add, edit and delete rewrites both copies in one multi-path
 * update** (2026-12-09, [ContactWritePlan]): the private list and, when the
 * account wears a band, `devices/{band}/contacts`, the copy the band texts
 * from. It replaced the transaction on `emergency_contacts`, which cannot
 * span two paths. The cap of three and the duplicate check run on the list
 * read just before; two phones editing at the same moment end with the last
 * write's list (docs/database-rules.md §12).
 *
 * Failures are mapped by [DatabaseError.getCode] through
 * [FirebaseDatabaseErrorMapper] - see its KDoc for why the listener forms are
 * used instead of `.await()`.
 *
 * Nothing here logs: not a uid, not a contact name, not a phone number.
 *
 * @param database the shared instance from
 *   [FirebaseProvider][com.example.guardband.data.FirebaseProvider].
 * @param auth read for the current uid only; no sign-in call is made here.
 */
class FirebaseContactRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : ContactRepository {

    override fun observeContacts(): Flow<Result<List<EmergencyContact>>> = callbackFlow {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            // A real failure, not an empty list: the screen must be able to
            // tell "you have no contacts" from "we could not look".
            send(Result.failure(ContactError.NotSignedIn))
            close()
            return@callbackFlow
        }

        val ref = contactsRef(uid)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(Result.success(ContactFields.fromSnapshot(snapshot)))
            }

            // The flow stays open: the listener is still attached, so a
            // reconnect or a rules fix can make the next emission succeed.
            override fun onCancelled(error: DatabaseError) {
                trySend(Result.failure(FirebaseDatabaseErrorMapper.map(error)))
            }
        }

        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    override suspend fun addContact(contact: EmergencyContact): Result<EmergencyContact> =
        contactResult {
            val uid = requireUid()
            val key = contactsRef(uid).push().key ?: throw ContactError.Unknown(null)
            commit(uid, ContactWritePlan.Change.Add(contact, key)).first { it.id == key }
        }

    override suspend fun updateContact(contact: EmergencyContact): Result<Unit> = contactResult {
        commit(requireUid(), ContactWritePlan.Change.Update(contact))
        Unit
    }

    override suspend fun deleteContact(contactId: String): Result<Unit> = contactResult {
        commit(requireUid(), ContactWritePlan.Change.Delete(contactId))
        Unit
    }

    override suspend fun toggleEmergency(contactId: String, emergency: Boolean): Result<Unit> =
        contactResult {
            if (contactId.isBlank()) throw ContactError.NotFound
            val ref = contactsRef(requireUid()).child(contactId)

            suspendCancellableCoroutine { continuation ->
                ref.child(ContactFields.FIELD_EMERGENCY)
                    .setValue(emergency) { error, _ ->
                        if (!continuation.isActive) return@setValue
                        if (error != null) {
                            continuation.resumeWithException(FirebaseDatabaseErrorMapper.map(error))
                        } else {
                            continuation.resume(Unit)
                        }
                    }
            }
        }

    // ── Plumbing ──────────────────────────────────────────────────────────────

    private fun contactsRef(uid: String): DatabaseReference =
        database.getReference(NODE_USERS)
            .child(uid)
            .child(ContactFields.NODE_EMERGENCY_CONTACTS)

    private fun requireUid(): String = auth.currentUser?.uid ?: throw ContactError.NotSignedIn

    /**
     * Reads `users/{uid}` once, applies [change] to its contacts with
     * [ContactWritePlan.apply], and writes both copies in one multi-path update
     * ([ContactWritePlan.paths]). Returns the list it stored.
     *
     * The read gives the stored list, the band the account wears and its
     * name (the band copy's first name). A refused change throws its
     * [ContactError] before anything is written. With no answer within
     * [TIMEOUT_MS] it fails with [ContactError.Network]: an RTDB read made
     * offline waits rather than failing. A write that times out may still land
     * once the phone reconnects, both copies together, and the list on screen
     * then follows the listener.
     */
    private suspend fun commit(uid: String, change: ContactWritePlan.Change): List<EmergencyContact> =
        withTimeoutOrNull(TIMEOUT_MS) {
            val user = database.getReference(NODE_USERS).child(uid).readOnce()
            val current = ContactFields.fromSnapshot(user.child(ContactFields.NODE_EMERGENCY_CONTACTS))
            val band = user.child(FIELD_BAND).value as? String
            val name = user.child(FIELD_NAME).value as? String

            val next = ContactWritePlan.apply(current, change).getOrThrow()
            database.reference.updatePaths(
                ContactWritePlan.paths(uid, band, next, name, ServerValue.TIMESTAMP)
            )
            next
        } ?: throw ContactError.Network

    private suspend fun DatabaseReference.readOnce(): DataSnapshot =
        suspendCancellableCoroutine { continuation ->
            addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (continuation.isActive) continuation.resume(snapshot)
                }

                override fun onCancelled(error: DatabaseError) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(FirebaseDatabaseErrorMapper.map(error))
                    }
                }
            })
        }

    private suspend fun DatabaseReference.updatePaths(updates: Map<String, Any?>): Unit =
        suspendCancellableCoroutine { continuation ->
            updateChildren(updates) { error, _ ->
                if (!continuation.isActive) return@updateChildren
                if (error == null) {
                    continuation.resume(Unit)
                } else {
                    continuation.resumeWithException(FirebaseDatabaseErrorMapper.map(error))
                }
            }
        }

    /**
     * Runs [block] and maps anything it throws to a [ContactError].
     *
     * [CancellationException] is rethrown so a cancelled viewModelScope stays
     * cancelled instead of being reported to the user as a failure.
     */
    private inline fun <T> contactResult(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(FirebaseDatabaseErrorMapper.map(e))
        }

    private companion object {
        const val NODE_USERS = "users"
        const val FIELD_BAND = "band"
        const val FIELD_NAME = "name"
        const val TIMEOUT_MS = 10_000L
    }
}
