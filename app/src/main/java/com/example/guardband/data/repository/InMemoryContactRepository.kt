package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * [ContactRepository] backed by [InMemoryStore].
 *
 * Kept as the test double for [FirebaseContactRepository] - nothing in the app
 * wires it any more. Every change goes through the same [ContactWritePlan]
 * (the rules, the cap, duplicates, the band's selection), so the two return
 * the same [ContactError]s and build the same multi-path update.
 *
 * What it adds for tests: the account wears [band] (none by default), each
 * update the Firebase one would send is kept in [writes], and [failNextWrite]
 * makes the next write fail as a whole, as a refused or dropped
 * `updateChildren` does, leaving both copies untouched.
 *
 * Contacts are one global list, not per user, which is why
 * [ContactError.NotSignedIn] never comes out of here.
 */
class InMemoryContactRepository(
    private val band: () -> String? = { null },
    private val profileName: () -> String? = { null }
) : ContactRepository {

    /** Every multi-path update that landed, in order. */
    val writes = mutableListOf<Map<String, Any?>>()

    /** When set, the next write fails with it and nothing is stored. Cleared once used. */
    var failNextWrite: ContactError? = null

    private var nextId = 0

    override fun observeContacts(): Flow<Result<List<EmergencyContact>>> = flow {
        delay(InMemoryStore.SIMULATED_DELAY_MS)
        emitAll(InMemoryStore.contacts.map { Result.success(it) })
    }

    override suspend fun addContact(contact: EmergencyContact): Result<EmergencyContact> {
        // Sorts after any seeded id ("c-01", a test's "seed-0"), in the order
        // added, as a push id sorts after every older one.
        val id = "z-%013d-%04d".format(System.currentTimeMillis(), nextId++)
        return commit(ContactWritePlan.Change.Add(contact, id)).map { list -> list.first { it.id == id } }
    }

    override suspend fun updateContact(contact: EmergencyContact): Result<Unit> =
        commit(ContactWritePlan.Change.Update(contact)).map { }

    override suspend fun deleteContact(contactId: String): Result<Unit> =
        commit(ContactWritePlan.Change.Delete(contactId)).map { }

    override suspend fun toggleEmergency(contactId: String, emergency: Boolean): Result<Unit> {
        if (contactId.isBlank()) return Result.failure(ContactError.NotFound)
        val current = InMemoryStore.getContacts()
        if (current.none { it.id == contactId }) return Result.failure(ContactError.NotFound)
        InMemoryStore.replaceContacts(current.map { if (it.id == contactId) it.copy(isEmergency = emergency) else it })
        return Result.success(Unit)
    }

    private fun commit(change: ContactWritePlan.Change): Result<List<EmergencyContact>> =
        ContactWritePlan.apply(InMemoryStore.getContacts(), change).mapCatching { next ->
            failNextWrite?.let { failNextWrite = null; throw it }
            writes += ContactWritePlan.paths(UID, band(), next, profileName(), TIMESTAMP)
            InMemoryStore.replaceContacts(next)
            next
        }

    companion object {
        /** The uid the recorded writes are made under. */
        const val UID = "in-memory-user"

        /** Stands in for the server timestamp in [writes]. */
        val TIMESTAMP: Map<String, String> = mapOf(".sv" to "timestamp")
    }
}
