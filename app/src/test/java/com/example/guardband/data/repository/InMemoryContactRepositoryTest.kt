package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CRUD, the Safety tab's rules and the two-copy write, against the in-memory
 * double.
 *
 * Stands in for [FirebaseContactRepository], which cannot be unit-tested: it
 * needs a real [com.google.firebase.database.FirebaseDatabase] and the project
 * declares no mocking library. Both go through [ContactWritePlan], so these
 * tests cover the rules and the update each change sends; what they cannot
 * cover is RTDB applying it.
 *
 * [InMemoryStore] is a process-wide object, so each test seeds it and the
 * last puts back the default seed.
 */
class InMemoryContactRepositoryTest {

    private var band: String? = "bandW0001"
    private val repository = InMemoryContactRepository(band = { band }, profileName = { "Ana Cruz" })

    private val defaultSeed = InMemoryStore.getContacts()

    @After
    fun restoreStore() {
        InMemoryStore.replaceContacts(defaultSeed)
    }

    private fun resetStore(to: List<EmergencyContact>) {
        InMemoryStore.replaceContacts(to)
    }

    private fun seed(count: Int): List<EmergencyContact> = List(count) { index ->
        EmergencyContact(
            id = "seed-$index",
            name = "Contact $index",
            phone = "+63917123456$index",
            relationship = "Friend",
            isEmergency = index == 0
        )
    }

    private val valid = EmergencyContact(name = "Jordan Lee", phone = "09171234500")

    private val usersPath = "users/${InMemoryContactRepository.UID}/emergency_contacts"
    private val bandPath = "devices/bandW0001/contacts"

    @Suppress("UNCHECKED_CAST")
    private fun bandList(write: Map<String, Any?>): Map<String, Map<String, Any>>? =
        (write[bandPath] as Map<String, Any>)["list"] as Map<String, Map<String, Any>>?

    // ── Reads ─────────────────────────────────────────────────────────────────

    @Test
    fun `observeContacts emits the stored list`() = runTest {
        resetStore(seed(3))

        assertEquals(3, repository.observeContacts().first().getOrThrow().size)
    }

    // ── Add ───────────────────────────────────────────────────────────────────

    @Test
    fun `adding stores the contact with the phone normalised`() = runTest {
        resetStore(seed(1))

        val saved = repository.addContact(valid).getOrThrow()

        assertEquals("+639171234500", saved.phone)
        assertTrue(saved.id.isNotBlank())
        assertEquals(2, InMemoryStore.getContacts().size)
    }

    @Test
    fun `adding trims the name and stores no relationship`() = runTest {
        resetStore(emptyList())

        val saved = repository
            .addContact(valid.copy(name = "  Jordan Lee  ", relationship = "Friend"))
            .getOrThrow()

        assertEquals("Jordan Lee", saved.name)
        assertEquals("", saved.relationship)
    }

    @Test
    fun `the bare 9XXXXXXXXX spelling is accepted`() = runTest {
        resetStore(emptyList())

        assertEquals("+639171234500", repository.addContact(valid.copy(phone = "9171234500")).getOrThrow().phone)
    }

    @Test
    fun `a number that is not a PH mobile is refused as a validation failure`() = runTest {
        resetStore(emptyList())

        assertEquals(ContactError.Validation, repository.addContact(valid.copy(phone = "0912")).exceptionOrNull())
        assertEquals(
            ContactError.Validation,
            repository.addContact(valid.copy(phone = "+14155550123")).exceptionOrNull()
        )
        assertTrue(InMemoryStore.getContacts().isEmpty())
        assertTrue(repository.writes.isEmpty())
    }

    @Test
    fun `a blank name is refused as a validation failure`() = runTest {
        resetStore(emptyList())

        assertEquals(ContactError.Validation, repository.addContact(valid.copy(name = "   ")).exceptionOrNull())
    }

    @Test
    fun `a fourth contact is refused at the cap and nothing is written`() = runTest {
        resetStore(seed(3))

        assertEquals(ContactError.MaximumContacts, repository.addContact(valid).exceptionOrNull())
        assertEquals(3, InMemoryStore.getContacts().size)
        assertTrue(repository.writes.isEmpty())
    }

    @Test
    fun `an account over the cap from before it cannot add, and keeps all it has`() = runTest {
        resetStore(seed(5))

        assertEquals(ContactError.MaximumContacts, repository.addContact(valid).exceptionOrNull())
        assertEquals(5, InMemoryStore.getContacts().size)
    }

    @Test
    fun `a number already stored is refused as a duplicate`() = runTest {
        resetStore(seed(1))

        assertEquals(
            ContactError.Duplicate,
            repository.addContact(valid.copy(phone = "0917 123 4560")).exceptionOrNull()
        )
    }

    // ── Update ────────────────────────────────────────────────────────────────

    @Test
    fun `updating replaces the name and number and drops relationship and emergency`() = runTest {
        resetStore(seed(3))

        assertTrue(
            repository.updateContact(
                EmergencyContact(id = "seed-0", name = "Morgan Smith", phone = "639181234568", relationship = "Kin")
            ).isSuccess
        )

        val stored = InMemoryStore.getContacts().single { it.id == "seed-0" }
        assertEquals("Morgan Smith", stored.name)
        assertEquals("+639181234568", stored.phone)
        assertEquals("", stored.relationship)
        assertFalse(stored.isEmergency)
    }

    @Test
    fun `an edit is allowed over the cap`() = runTest {
        resetStore(seed(5))

        assertTrue(repository.updateContact(valid.copy(id = "seed-4")).isSuccess)
    }

    @Test
    fun `updating an unknown id or a blank one reports NotFound`() = runTest {
        resetStore(seed(3))

        assertEquals(ContactError.NotFound, repository.updateContact(valid.copy(id = "no-such-contact")).exceptionOrNull())
        assertEquals(ContactError.NotFound, repository.updateContact(valid).exceptionOrNull())
        assertEquals(3, InMemoryStore.getContacts().size)
    }

    @Test
    fun `updating validates the phone too`() = runTest {
        resetStore(seed(3))

        assertEquals(
            ContactError.Validation,
            repository.updateContact(valid.copy(id = "seed-1", phone = "nope")).exceptionOrNull()
        )
        assertEquals("+639171234561", InMemoryStore.getContacts().single { it.id == "seed-1" }.phone)
    }

    @Test
    fun `an edit may not take another contact's number`() = runTest {
        resetStore(seed(2))

        assertEquals(
            ContactError.Duplicate,
            repository.updateContact(valid.copy(id = "seed-1", phone = "+639171234560")).exceptionOrNull()
        )
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    @Test
    fun `deleting one of several works`() = runTest {
        resetStore(seed(2))

        assertTrue(repository.deleteContact("seed-0").isSuccess)
        assertEquals(1, InMemoryStore.getContacts().size)
    }

    @Test
    fun `the last contact can be deleted, leaving none`() = runTest {
        resetStore(seed(1))

        assertTrue(repository.deleteContact("seed-0").isSuccess)
        assertTrue(InMemoryStore.getContacts().isEmpty())
    }

    @Test
    fun `deleting an unknown or blank id reports NotFound`() = runTest {
        resetStore(seed(2))

        assertEquals(ContactError.NotFound, repository.deleteContact("no-such-contact").exceptionOrNull())
        assertEquals(ContactError.NotFound, repository.deleteContact("").exceptionOrNull())
    }

    // ── The two copies ────────────────────────────────────────────────────────

    @Test
    fun `an add writes both copies in one update`() = runTest {
        resetStore(seed(1))

        repository.addContact(valid).getOrThrow()

        val write = repository.writes.single()
        assertEquals(setOf(usersPath, bandPath), write.keys)
        @Suppress("UNCHECKED_CAST")
        assertEquals(2, (write[usersPath] as Map<String, Any>).size)
        assertEquals(
            listOf("+639171234560", "+639171234500"),
            bandList(write)!!.values.map { it["phone"] }
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals("Ana", (write[bandPath] as Map<String, Any>)["wearerName"])
    }

    @Test
    fun `an edit and a delete rewrite the band copy too`() = runTest {
        resetStore(seed(2))

        repository.updateContact(valid.copy(id = "seed-1", name = "Lola")).getOrThrow()
        repository.deleteContact("seed-0").getOrThrow()

        assertEquals(listOf("Contact 0", "Lola"), bandList(repository.writes[0])!!.values.map { it["name"] })
        assertEquals(listOf("Lola"), bandList(repository.writes[1])!!.values.map { it["name"] })
    }

    @Test
    fun `deleting the last contact removes the private node and leaves an empty band list`() = runTest {
        resetStore(seed(1))

        repository.deleteContact("seed-0").getOrThrow()

        val write = repository.writes.single()
        assertTrue(write.containsKey(usersPath))
        assertNull(write[usersPath])
        assertNull(bandList(write))
        @Suppress("UNCHECKED_CAST")
        assertTrue((write[bandPath] as Map<String, Any>).containsKey("updatedAt"))
    }

    @Test
    fun `an account with no band writes only the private copy`() = runTest {
        band = null
        resetStore(emptyList())

        repository.addContact(valid).getOrThrow()

        assertEquals(setOf(usersPath), repository.writes.single().keys)
    }

    @Test
    fun `a failed write changes neither copy and the list stays as stored`() = runTest {
        resetStore(seed(2))
        repository.failNextWrite = ContactError.Network

        assertEquals(ContactError.Network, repository.addContact(valid).exceptionOrNull())
        assertEquals(seed(2), InMemoryStore.getContacts())
        assertTrue(repository.writes.isEmpty())

        // The failure is used once: the retry lands.
        assertTrue(repository.addContact(valid).isSuccess)
        assertEquals(1, repository.writes.size)
    }

    @Test
    fun `contacts from before the rules are rewritten as stored, and only the valid ones reach the band`() = runTest {
        resetStore(
            listOf(
                EmergencyContact("seed-0", "Abroad", "+14155550123"),
                EmergencyContact("seed-1", "Mama", "+639170000001"),
                EmergencyContact("seed-2", "Papa", "+639170000002"),
                EmergencyContact("seed-3", "Lola", "+639170000003"),
                EmergencyContact("seed-4", "Lolo", "+639170000004")
            )
        )

        repository.deleteContact("seed-4").getOrThrow()

        val write = repository.writes.single()
        @Suppress("UNCHECKED_CAST")
        val private = write[usersPath] as Map<String, Map<String, Any>>
        assertEquals("+14155550123", private.getValue("seed-0")["phone"])
        assertEquals(listOf("Mama", "Papa", "Lola"), bandList(write)!!.values.map { it["name"] })
    }
}
