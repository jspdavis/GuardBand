package com.example.guardband.data.repository

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy.NotTexted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [BandContactsCopy]: which contacts the band gets, and the node it is sent as. */
class BandContactsCopyTest {

    private fun contact(id: String, phone: String, name: String = "Name $id") =
        EmergencyContact(id = id, name = name, phone = phone, relationship = "Friend")

    private val TS = mapOf(".sv" to "timestamp")

    // ── Selection ─────────────────────────────────────────────────────────────

    @Test
    fun `no contacts means nothing on the band and nothing left out`() {
        val selection = BandContactsCopy.select(emptyList())
        assertTrue(selection.onBand.isEmpty())
        assertTrue(selection.notTexted.isEmpty())
    }

    @Test
    fun `up to three valid contacts all go on the band, in push-id order`() {
        val selection = BandContactsCopy.select(
            listOf(contact("-Nc", "+639170000003"), contact("-Na", "09170000001"), contact("-Nb", "+639170000002"))
        )
        assertEquals(listOf("-Na", "-Nb", "-Nc"), selection.onBand.map { it.id })
        assertEquals("+639170000001", selection.onBand[0].phone)
        assertTrue(selection.notTexted.isEmpty())
    }

    @Test
    fun `beyond three, the earliest three go on the band and the rest are over the limit`() {
        val selection = BandContactsCopy.select((5 downTo 1).map { contact("-N$it", "+63917000000$it") })
        assertEquals(listOf("-N1", "-N2", "-N3"), selection.onBand.map { it.id })
        assertEquals(mapOf("-N4" to NotTexted.OVER_LIMIT, "-N5" to NotTexted.OVER_LIMIT), selection.notTexted)
    }

    @Test
    fun `a number from abroad is skipped and the next valid one takes its place`() {
        val selection = BandContactsCopy.select(
            listOf(
                contact("-N1", "+14155550123"),
                contact("-N2", "+639170000002"),
                contact("-N3", "+639170000003"),
                contact("-N4", "+639170000004"),
                contact("-N5", "+639170000005")
            )
        )
        assertEquals(listOf("-N2", "-N3", "-N4"), selection.onBand.map { it.id })
        assertEquals(NotTexted.NOT_PH_MOBILE, selection.notTexted["-N1"])
        assertEquals(NotTexted.OVER_LIMIT, selection.notTexted["-N5"])
    }

    @Test
    fun `a repeated number goes on the band once`() {
        val selection = BandContactsCopy.select(
            listOf(contact("-N1", "+639171234567"), contact("-N2", "09171234567"), contact("-N3", "+639170000003"))
        )
        assertEquals(listOf("-N1", "-N3"), selection.onBand.map { it.id })
        assertEquals(NotTexted.DUPLICATE, selection.notTexted["-N2"])
    }

    @Test
    fun `an old record with a blank name is left out with its own reason`() {
        val selection = BandContactsCopy.select(listOf(contact("-N1", "+639171234567", name = "  ")))
        assertTrue(selection.onBand.isEmpty())
        assertEquals(NotTexted.NAME_INVALID, selection.notTexted["-N1"])
    }

    @Test
    fun `an old record with a name over the limit gets the same reason`() {
        val long = "a".repeat(SafetyContactRules.MAX_NAME_LENGTH + 1)
        val selection = BandContactsCopy.select(
            listOf(contact("-N1", "+639171234567", name = long), contact("-N2", "+639171234568"))
        )
        assertEquals(listOf("-N2"), selection.onBand.map { it.id })
        assertEquals(NotTexted.NAME_INVALID, selection.notTexted["-N1"])
    }

    @Test
    fun `names go on the band trimmed`() {
        val selection = BandContactsCopy.select(listOf(contact("-N1", "+639171234567", name = "  Lola ")))
        assertEquals("Lola", selection.onBand.single().name)
    }

    // ── Wearer name ───────────────────────────────────────────────────────────

    @Test
    fun `only the first name goes on the band`() {
        assertEquals("Ana", BandContactsCopy.wearerFirstName("  Ana Maria Cruz "))
        assertEquals("Ana", BandContactsCopy.wearerFirstName("Ana"))
    }

    @Test
    fun `no name, or a blank one, is null`() {
        assertNull(BandContactsCopy.wearerFirstName(null))
        assertNull(BandContactsCopy.wearerFirstName(""))
        assertNull(BandContactsCopy.wearerFirstName("   "))
    }

    @Test
    fun `a long first name is capped at forty characters`() {
        assertEquals(40, BandContactsCopy.wearerFirstName("x".repeat(60) + " Cruz")?.length)
    }

    @Test
    fun `the cap never splits a two-unit character`() {
        val name = "a".repeat(39) + "😀"
        val capped = BandContactsCopy.wearerFirstName(name)
        assertEquals("a".repeat(39), capped)
        assertFalse(capped!!.last().isHighSurrogate())
    }

    // ── Wire shape ────────────────────────────────────────────────────────────

    @Test
    fun `the node holds the timestamp, the wearer's name and the list keyed 0 to 2`() {
        val selection = BandContactsCopy.select(
            listOf(contact("-N1", "09170000001", "Mama"), contact("-N2", "09170000002", "Papa"))
        )
        assertEquals(
            mapOf(
                "updatedAt" to TS,
                "wearerName" to "Ana",
                "list" to mapOf(
                    "0" to mapOf("name" to "Mama", "phone" to "+639170000001"),
                    "1" to mapOf("name" to "Papa", "phone" to "+639170000002")
                )
            ),
            BandContactsCopy.toWire(selection, "Ana", TS)
        )
    }

    @Test
    fun `an empty list is still written, with its timestamp and no list`() {
        assertEquals(
            mapOf("updatedAt" to TS),
            BandContactsCopy.toWire(BandContactsCopy.select(emptyList()), null, TS)
        )
    }

    @Test
    fun `the band never receives an id, a relationship or the emergency flag`() {
        val wire = BandContactsCopy.toWire(
            BandContactsCopy.select(listOf(contact("-N1", "+639170000001"))), null, TS
        )
        @Suppress("UNCHECKED_CAST")
        val entry = (wire["list"] as Map<String, Map<String, Any>>).getValue("0")
        assertEquals(setOf("name", "phone"), entry.keys)
    }

    @Test
    fun `more than three stored never puts a fourth key on the wire`() {
        val wire = BandContactsCopy.toWire(
            BandContactsCopy.select((1..6).map { contact("-N$it", "+63917000000$it") }), null, TS
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals(setOf("0", "1", "2"), (wire["list"] as Map<String, Any>).keys)
    }
}
