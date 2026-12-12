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
 * [ShareTokenRepository] on the Realtime Database: `users/{uid}/band`, then
 * `devices/{band}/shareToken` (readable and writable by the band's owner;
 * RTDBS-RULES.md, docs/database-rules.md §18).
 *
 * Read first, write only when absent, and on a refused write read again:
 * the rules make the token write-once, so a refusal right after an absent
 * read means another phone of the same account won the race. No
 * transaction: a transaction's no-op commit would rewrite the value, which
 * write-once refuses.
 *
 * Every write here is on its own, never part of the pairing or Delete
 * account multi-path writes: against a ruleset without `shareToken` it is
 * refused, and inside those writes it would fail them whole. Nothing here
 * logs; a token is a credential.
 */
class FirebaseShareTokenRepository(
    private val database: FirebaseDatabase,
    private val auth: FirebaseAuth,
    private val newToken: () -> String = { ShareToken.generate() }
) : ShareTokenRepository {

    private val root: DatabaseReference get() = database.reference

    override suspend fun ensureShareToken(): Result<String?> {
        val uid = auth.currentUser?.uid ?: return Result.failure(BandError.NotSignedIn)
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                val band = root.child(NODE_USERS).child(uid).child(FIELD_BAND).readOnce().value as? String
                    ?: return@withTimeoutOrNull Result.success(null)
                val ref = root.child(NODE_DEVICES).child(band).child(ShareToken.FIELD)
                val stored = ref.readOnce().value
                if (ShareToken.isValid(stored)) return@withTimeoutOrNull Result.success(stored as String)

                val token = newToken()
                try {
                    ref.write(token)
                    Result.success(token)
                } catch (e: BandError.PermissionDenied) {
                    // Write-once: another phone wrote it between the read and here.
                    val winner = ref.readOnce().value
                    if (ShareToken.isValid(winner)) Result.success(winner as String) else Result.failure(e)
                }
            } ?: Result.failure(BandError.Network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: BandError) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(BandError.Network)
        }
    }

    private suspend fun DatabaseReference.readOnce(): DataSnapshot =
        suspendCancellableCoroutine { cont ->
            addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(s: DataSnapshot) {
                    if (cont.isActive) cont.resume(s)
                }

                override fun onCancelled(e: DatabaseError) {
                    if (cont.isActive) cont.resumeWithException(errorOf(e))
                }
            })
        }

    private suspend fun DatabaseReference.write(value: String): Unit =
        suspendCancellableCoroutine { cont ->
            setValue(value) { error, _ ->
                if (!cont.isActive) return@setValue
                if (error == null) cont.resume(Unit) else cont.resumeWithException(errorOf(error))
            }
        }

    /** By code, never by message (CLAUDE.md, "Firebase"). */
    private fun errorOf(error: DatabaseError): BandError = when (error.code) {
        DatabaseError.PERMISSION_DENIED -> BandError.PermissionDenied
        else -> BandError.Network
    }

    private companion object {
        const val NODE_USERS = "users"
        const val NODE_DEVICES = "devices"
        const val FIELD_BAND = "band"
        const val TIMEOUT_MS = 10_000L
    }
}
