package com.example.guardband.data.repository

import com.example.guardband.data.model.CircleRole
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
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
 * [PhoneRepository] on the Realtime Database: `users/{uid}/phone`, and the
 * copy in `circlePhones/{circle}/{uid}` for every Circle the account guards
 * ([PhoneWritePlan]).
 *
 * The Circles guarded are read just before the write (the account's
 * `userCircles` list, then each Circle's own record), so a Circle joined or
 * left a moment ago is counted right. A Circle the account can no longer
 * read is skipped.
 *
 * Failures are mapped by code, never by message. Nothing here logs.
 */
class FirebasePhoneRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : PhoneRepository {

    private val root: DatabaseReference get() = database.reference

    override fun observeOwnPhone(): Flow<Result<String?>> {
        val uid = auth.currentUser?.uid ?: return flowOf(Result.failure(PhoneError.NotSignedIn))
        return callbackFlow {
            val ref = root.child(PhoneWritePlan.NODE_USERS).child(uid).child(PhoneWritePlan.FIELD_PHONE)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(Result.success(PhoneWritePlan.storedForm(snapshot.value)))
                }

                override fun onCancelled(error: DatabaseError) {
                    trySend(Result.failure(mapError(error)))
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }.distinctUntilChanged()
    }

    override fun suggestedPhone(): String? = PhoneWritePlan.storedForm(auth.currentUser?.phoneNumber)

    override suspend fun savePhone(raw: String?): Result<String?> {
        val uid = auth.currentUser?.uid ?: return Result.failure(PhoneError.NotSignedIn)
        val phone = when (val input = PhoneWritePlan.inputOf(raw)) {
            PhoneWritePlan.Input.Invalid -> return Result.failure(PhoneError.Invalid)
            PhoneWritePlan.Input.Remove -> null
            is PhoneWritePlan.Input.Store -> input.phone
        }
        return try {
            val guarded = withTimeoutOrNull(TIMEOUT_MS) { guardedCircleIds(uid) } ?: throw PhoneError.Network
            withTimeoutOrNull(TIMEOUT_MS) {
                root.updatePaths(PhoneWritePlan.paths(uid, phone, guarded))
            } ?: throw PhoneError.Unconfirmed
            Result.success(phone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PhoneError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(PhoneError.Network)
        }
    }

    /** The Circles the account is a guardian of, read now. */
    private suspend fun guardedCircleIds(uid: String): List<String> {
        val ids = root.child(CircleWritePlan.NODE_USER_CIRCLES).child(uid).readOnce().children.mapNotNull { it.key }
        return ids.filter { circleId ->
            val role = try {
                root.child(CircleWritePlan.NODE_CIRCLES).child(circleId)
                    .child(CircleWritePlan.NODE_MEMBERS).child(uid).child(CircleWritePlan.FIELD_ROLE)
                    .readOnce().value as? String
            } catch (e: PhoneError.PermissionDenied) {
                null // removed, or the Circle is gone: no copy to keep there
            }
            role == CircleRole.GUARDIAN.wire
        }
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

    /** By code, never by message. */
    private fun mapError(error: DatabaseError): PhoneError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> PhoneError.PermissionDenied
        else -> PhoneError.Network
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
