package com.example.guardband.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [DisplayNameRepository] on the Realtime Database: `users/{uid}/displayName`,
 * and the copy in `circles/{circle}/members/{uid}/displayName` for every
 * Circle the account is a member of ([DisplayNameWritePlan]).
 *
 * The Circles are read just before the write (the account's `userCircles`
 * list, then whether its own member record is still there), so a Circle
 * joined or left a moment ago is counted right. A Circle the account can no
 * longer read is skipped: writing into it would be refused, and with it the
 * whole update.
 *
 * Failures are mapped by code, never by message. Nothing here logs.
 */
class FirebaseDisplayNameRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth
) : DisplayNameRepository {

    private val root: DatabaseReference get() = database.reference

    override suspend fun saveDisplayName(raw: String?): Result<String?> {
        val uid = auth.currentUser?.uid ?: return Result.failure(DisplayNameError.NotSignedIn)
        val name = when (val input = DisplayNameWritePlan.inputOf(raw)) {
            DisplayNameWritePlan.Input.TooLong -> return Result.failure(DisplayNameError.TooLong)
            DisplayNameWritePlan.Input.Invalid -> return Result.failure(DisplayNameError.Invalid)
            DisplayNameWritePlan.Input.Reset -> null
            is DisplayNameWritePlan.Input.Store -> input.name
        }
        return try {
            val circles = withTimeoutOrNull(TIMEOUT_MS) { memberCircleIds(uid) } ?: throw DisplayNameError.Network
            withTimeoutOrNull(TIMEOUT_MS) {
                root.updatePaths(DisplayNameWritePlan.paths(uid, name, circles))
            } ?: throw DisplayNameError.Unconfirmed
            Result.success(name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DisplayNameError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(DisplayNameError.Network)
        }
    }

    /** The Circles the account is a member of (owner or guardian), read now. */
    private suspend fun memberCircleIds(uid: String): List<String> {
        val ids = root.child(CircleWritePlan.NODE_USER_CIRCLES).child(uid).readOnce().children.mapNotNull { it.key }
        return ids.filter { circleId ->
            try {
                root.child(CircleWritePlan.NODE_CIRCLES).child(circleId)
                    .child(CircleWritePlan.NODE_MEMBERS).child(uid).child(CircleWritePlan.FIELD_ROLE)
                    .readOnce().exists()
            } catch (e: DisplayNameError.PermissionDenied) {
                false // removed, or the Circle is gone: no copy to keep there
            }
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
    private fun mapError(error: DatabaseError): DisplayNameError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> DisplayNameError.PermissionDenied
        else -> DisplayNameError.Network
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
