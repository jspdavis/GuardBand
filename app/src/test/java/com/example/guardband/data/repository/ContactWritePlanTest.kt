package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.ContactWritePlan.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ContactWritePlan]: the list each change leaves, and the paths it writes,
 * for a contact change and for a pairing.
 */
class ContactWritePlanTest {

    private val TS = mapOf(".sv" to "timestamp")

    private fun contact(id: String, phone: String, name: String = "N$id") =
        EmergencyContact(id = id, name = name, phone = phone, relationship = "Friend")

    @Suppress("UNCHECKED_CAST")
    private fun bandPhones(copy: Any?): List<String>? =
        ((copy as Map<String, Any>)["list"] as Map<String, Map<String, Any>>?)?.values?.map { it["phone"] as String }

    // ── apply ─────────────────────────────────────────────────────────────────

    @Test
    fun `an add appends the checked contact under the new id`() {
        val next = ContactWritePlan.apply(emptyList(), Change.Add(EmergencyContact(name = " A ", phone = "09170000001"), "-N1"))
        assertEquals(listOf(EmergencyContact("-N1", "A", "+639170000001")), next.getOrThrow())
    }

    @Test
    fun `refusals map to their ContactError`() {
        val three = (1..3).map { contact("-N$it", "+63917000000$it") }
        val add = { list: List<EmergencyContact>, phone: String ->
            ContactWritePlan.apply(list, Change.Add(EmergencyContact(name = "X", phone = phone), "-N9")).exceptionOrNull()
        }
        assertEquals(ContactError.MaximumContacts, add(three, "09170000009"))
        assertEquals(ContactError.Duplicate, add(three.take(2), "09170000001"))
        assertEquals(ContactError.Validation, add(emptyList(), "12345"))
    }

    @Test
    fun `an update keeps the id and order, and a delete removes only its contact`() {
        val list = (1..3).map { contact("-N$it", "+63917000000$it") }
        val updated = ContactWritePlan.apply(list, Change.Update(EmergencyContact("-N2", "Two", "9170000008"))).getOrThrow()
        assertEquals(listOf("-N1", "-N2", "-N3"), updated.map { it.id })
        assertEquals(EmergencyContact("-N2", "Two", "+639170000008"), updated[1])

        val deleted = ContactWritePlan.apply(list, Change.Delete("-N2")).getOrThrow()
        assertEquals(listOf("-N1", "-N3"), deleted.map { it.id })
    }

    @Test
    fun `an update or delete of a contact that is gone is NotFound`() {
        val list = listOf(contact("-N1", "+639170000001"))
        assertEquals(
            ContactError.NotFound,
            ContactWritePlan.apply(list, Change.Update(EmergencyContact("-N9", "X", "09170000002"))).exceptionOrNull()
        )
        assertEquals(ContactError.NotFound, ContactWritePlan.apply(list, Change.Delete("-N9")).exceptionOrNull())
        assertEquals(ContactError.NotFound, ContactWritePlan.apply(list, Change.Delete("")).exceptionOrNull())
    }

    // ── paths ─────────────────────────────────────────────────────────────────

    @Test
    fun `the private copy keeps only name and phone, keyed by id`() {
        val paths = ContactWritePlan.paths("u1", null, listOf(contact("-N1", "+639170000001", "Mama")), null, TS)
        assertEquals(
            mapOf("users/u1/emergency_contacts" to mapOf("-N1" to mapOf("name" to "Mama", "phone" to "+639170000001"))),
            paths
        )
    }

    @Test
    fun `with a band both copies are in the one update`() {
        val paths = ContactWritePlan.paths("u1", "bandA", listOf(contact("-N1", "+639170000001")), "Ana Cruz", TS)
        assertEquals(setOf("users/u1/emergency_contacts", "devices/bandA/contacts"), paths.keys)
        assertEquals(listOf("+639170000001"), bandPhones(paths["devices/bandA/contacts"]))
    }

    @Test
    fun `no contacts removes the private node and still writes the band an empty list`() {
        val paths = ContactWritePlan.paths("u1", "bandA", emptyList(), null, TS)
        assertTrue(paths.containsKey("users/u1/emergency_contacts"))
        assertNull(paths["users/u1/emergency_contacts"])
        assertEquals(mapOf("updatedAt" to TS), paths["devices/bandA/contacts"])
    }

    // ── pairing ───────────────────────────────────────────────────────────────

    @Test
    fun `pairing with more than three, or an invalid number, picks as a contact write does`() {
        val contacts = listOf(
            contact("-N1", "+14155550123"),
            contact("-N2", "+639170000002"),
            contact("-N3", "+639170000003"),
            contact("-N4", "+639170000004"),
            contact("-N5", "+639170000005")
        )
        val paired = ContactWritePlan.pairingPaths("bandNew", null, contacts, "Ana", TS)
        assertEquals(
            listOf("+639170000002", "+639170000003", "+639170000004"),
            bandPhones(paired["devices/bandNew/contacts"])
        )
        // The same as an ordinary write would send to that band.
        assertEquals(
            ContactWritePlan.paths("u1", "bandNew", contacts, "Ana", TS)["devices/bandNew/contacts"],
            paired["devices/bandNew/contacts"]
        )
    }

    @Test
    fun `moving to a new band removes the old band's copy`() {
        val paired = ContactWritePlan.pairingPaths("bandNew", "bandOld", emptyList(), null, TS)
        assertTrue(paired.containsKey("devices/bandOld/contacts"))
        assertNull(paired["devices/bandOld/contacts"])
        assertEquals(mapOf("updatedAt" to TS), paired["devices/bandNew/contacts"])
    }

    @Test
    fun `re-pairing the same band rewrites its copy and removes nothing`() {
        val paired = ContactWritePlan.pairingPaths("bandA", "bandA", emptyList(), null, TS)
        assertEquals(setOf("devices/bandA/contacts"), paired.keys)
        assertFalse(paired["devices/bandA/contacts"] == null)
    }

    @Test
    fun `the account's own number is refused as SelfPhone, on an add and an edit`() {
        val own = "+639171234567"
        assertEquals(
            ContactError.SelfPhone,
            ContactWritePlan.apply(emptyList(), Change.Add(EmergencyContact(name = "Me", phone = "09171234567"), "-N1"), own)
                .exceptionOrNull()
        )
        val list = listOf(EmergencyContact("-N1", "Ana", "+639170000001"))
        assertEquals(
            ContactError.SelfPhone,
            ContactWritePlan.apply(list, Change.Update(EmergencyContact("-N1", "Ana", "9171234567")), own).exceptionOrNull()
        )
    }
}
