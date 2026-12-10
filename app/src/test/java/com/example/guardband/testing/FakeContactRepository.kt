package com.example.guardband.testing

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.ContactRepository
import com.example.guardband.data.repository.ContactWritePlan
import com.example.guardband.data.repository.SafetyContactRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * [ContactRepository] holding contacts in a flow, so a test can assert what was
 * stored and can push a change at a collector mid-test.
 *
 * Applies the same rules as the real implementations ([ContactWritePlan.apply]:
 * at most 3, Philippine mobiles stored as `+639…`, no duplicates), because a
 * ViewModel test needs the repository to be the thing that says no. Each
 * `*Result` property lets a test pin a failure instead.
 */
class FakeContactRepository(
    initial: List<EmergencyContact> = emptyList(),
    var addResult: Result<EmergencyContact>? = null,
    var updateResult: Result<Unit>? = null,
    var deleteResult: Result<Unit>? = null
) : ContactRepository {

    private val contacts = MutableStateFlow(initial)

    /** Emitted instead of the contacts when a test wants the read to fail. */
    var observeResult: Result<List<EmergencyContact>>? = null

    /** Everything ever passed to [addContact], in call order. */
    val added = mutableListOf<EmergencyContact>()

    /** Everything ever passed to [updateContact], in call order. */
    val updated = mutableListOf<EmergencyContact>()

    /** Every id ever passed to [deleteContact], in call order. */
    val deleted = mutableListOf<String>()

    /** The current stored list, for assertions. */
    val stored: List<EmergencyContact> get() = contacts.value

    override fun observeContacts(): Flow<Result<List<EmergencyContact>>> =
        contacts.map { observeResult ?: Result.success(it) }

    override suspend fun addContact(contact: EmergencyContact): Result<EmergencyContact> {
        added += contact
        addResult?.let { return it }

        // Ids sort after any seeded id, in the order added, as push ids do.
        val id = "z-fake-%04d".format(++nextId)
        return commit(ContactWritePlan.Change.Add(contact, id)).map { list -> list.single { it.id == id } }
    }

    override suspend fun updateContact(contact: EmergencyContact): Result<Unit> {
        updated += contact
        updateResult?.let { return it }
        return commit(ContactWritePlan.Change.Update(contact)).map { }
    }

    override suspend fun deleteContact(contactId: String): Result<Unit> {
        deleted += contactId
        deleteResult?.let { return it }
        return commit(ContactWritePlan.Change.Delete(contactId)).map { }
    }

    /** The real rules ([ContactWritePlan.apply]): the cap, the number, duplicates, a missing id. */
    private fun commit(change: ContactWritePlan.Change): Result<List<EmergencyContact>> =
        ContactWritePlan.apply(contacts.value, change, ownPhone).onSuccess { contacts.value = it }

    /** The account's own number, as the real repository reads it with the list. */
    var ownPhone: String? = null

    private var nextId = 0

    companion object {
        /** One stored contact, `seed-0`. */
        fun oneContact(): List<EmergencyContact> = List(1) { index ->
            EmergencyContact(
                id = "seed-$index",
                name = "Contact $index",
                phone = "+63917123456$index",
                relationship = "Friend"
            )
        }

        /** Exactly [SafetyContactRules.MAX_CONTACTS] stored contacts, all texted: `seed-0`..`seed-2`. */
        fun atCap(): List<EmergencyContact> = List(SafetyContactRules.MAX_CONTACTS) { index ->
            EmergencyContact(
                id = "seed-$index",
                name = "Contact $index",
                phone = "+6391712345%02d".format(index),
                relationship = "Friend"
            )
        }
    }
}
