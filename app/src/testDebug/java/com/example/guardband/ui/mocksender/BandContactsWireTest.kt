package com.example.guardband.ui.mocksender

import com.example.guardband.ui.mocksender.BandContactsWire.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Reading `devices/{id}/contacts` as the REST API returns it, and checking
 * every entry again. Robolectric, because `org.json` is a stub on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
class BandContactsWireTest {

    private val ana = """{"name":"Ana","phone":"+639171234561"}"""
    private val ben = """{"name":"Ben","phone":"+639171234562"}"""
    private val cal = """{"name":"Cal","phone":"+639171234563"}"""

    @Test
    fun `an absent node is no copy`() {
        assertNull(BandContactsWire.parse(null))
        assertNull(BandContactsWire.parse(""))
        assertNull(BandContactsWire.parse(" null "))
    }

    @Test
    fun `the REST API's array form is read in order`() {
        val copy = BandContactsWire.parse("""{"updatedAt":1765260000000,"wearerName":"Ana","list":[$ben,$cal]}""")!!

        assertEquals(1765260000000L, copy.updatedAt)
        assertEquals("Ana", copy.wearerName)
        assertEquals(listOf(Recipient("Ben", "+639171234562"), Recipient("Cal", "+639171234563")), copy.recipients)
        assertTrue(copy.listPresent)
        assertTrue(copy.skipped.isEmpty())
    }

    @Test
    fun `the object form is read in key order, and holes are skipped`() {
        val asObject = BandContactsWire.parse("""{"updatedAt":1,"list":{"2":$cal,"0":$ana}}""")!!
        assertEquals(listOf("Ana", "Cal"), asObject.recipients.map { it.name })

        val withHole = BandContactsWire.parse("""{"updatedAt":1,"list":[$ana,null,$cal]}""")!!
        assertEquals(listOf("Ana", "Cal"), withHole.recipients.map { it.name })
        assertTrue(withHole.skipped.isEmpty())
    }

    @Test
    fun `no list is a copy with nobody in it, which the owner chose`() {
        val copy = BandContactsWire.parse("""{"updatedAt":1,"wearerName":"Ana"}""")!!

        assertTrue(copy.recipients.isEmpty())
        assertFalse(copy.listPresent)
    }

    @Test
    fun `more than three are cut at three, with a note`() {
        val dee = """{"name":"Dee","phone":"+639171234564"}"""
        val copy = BandContactsWire.parse("""{"updatedAt":1,"list":[$ana,$ben,$cal,$dee]}""")!!

        assertEquals(listOf("Ana", "Ben", "Cal"), copy.recipients.map { it.name })
        assertEquals(listOf("list entry 3 skipped: more than 3"), copy.skipped)
    }

    @Test
    fun `bad entries are skipped, never used, and never crash`() {
        val body = """{"updatedAt":1,"list":[
            {"name":"Lan","phone":"+6322345678"},
            {"name":"","phone":"+639171234562"},
            $cal,
            {"name":"Dup","phone":"+639171234563"},
            "not an object"
        ]}"""
        val copy = BandContactsWire.parse(body)!!

        assertEquals(listOf(Recipient("Cal", "+639171234563")), copy.recipients)
        assertEquals(
            listOf(
                "list entry 0 skipped: not a +639 mobile number",
                "list entry 1 skipped: name missing or too long",
                "list entry 3 skipped: more than 3",
                "list entry 4 skipped: more than 3"
            ),
            copy.skipped
        )
    }

    @Test
    fun `a repeated number inside the first three is skipped`() {
        val copy = BandContactsWire.parse("""{"updatedAt":1,"list":[$ana,{"name":"Again","phone":"+639171234561"}]}""")!!

        assertEquals(listOf("Ana"), copy.recipients.map { it.name })
        assertEquals(listOf("list entry 1 skipped: same number as an earlier entry"), copy.skipped)
    }

    @Test
    fun `a name over 100 characters is skipped`() {
        val long = "a".repeat(101)
        val copy = BandContactsWire.parse("""{"updatedAt":1,"list":[{"name":"$long","phone":"+639171234561"}]}""")!!

        assertTrue(copy.recipients.isEmpty())
        assertTrue(copy.listPresent)
    }

    @Test
    fun `an unusable wearer name falls back, with a note`() {
        val copy = BandContactsWire.parse("""{"updatedAt":1,"wearerName":"${"a".repeat(41)}","list":[$ana]}""")!!

        assertNull(copy.wearerName)
        assertEquals(1, copy.skipped.size)
    }

    @Test
    fun `the notes never name a person or a number`() {
        val body = """{"updatedAt":1,"list":[{"name":"Secret Person","phone":"+6322345678"},
            {"name":"","phone":"+639179998888"}]}"""
        val notes = BandContactsWire.parse(body)!!.skipped.joinToString()

        for (secret in listOf("Secret", "Person", "2345678", "9998888")) assertFalse(notes, notes.contains(secret))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a body that is not an object throws, so the cache keeps what it had`() {
        BandContactsWire.parse("[1,2,3]")
    }
}
