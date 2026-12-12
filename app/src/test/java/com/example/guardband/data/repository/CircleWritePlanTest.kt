package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CircleWritePlanTest {

    private val now = "TIMESTAMP"

    @Test
    fun `a creation is the band's Circle under the band's id, the owner its only wearer`() {
        val plan = CircleWritePlan.creation("bandW0001", "uid-w", "Ana Cruz", "https://p/a.jpg", now)

        assertEquals(setOf("circles/bandW0001", "userCircles/uid-w/bandW0001"), plan.keys)
        assertEquals(true, plan["userCircles/uid-w/bandW0001"])
        @Suppress("UNCHECKED_CAST")
        val circle = plan["circles/bandW0001"] as Map<String, Any?>
        assertEquals("uid-w", circle["ownerUid"])
        assertEquals("bandW0001", circle["bandId"])
        assertEquals(1, circle["memberCount"])
        assertEquals(now, circle["createdAt"])
        assertFalse("no name: a Circle has none since 2026-12-10", "name" in circle)
        assertFalse("no invite until the owner makes one", "activeInvite" in circle)
        assertEquals(
            mapOf("uid-w" to mapOf("role" to "wearer", "joinedAt" to now, "name" to "Ana Cruz", "photoUrl" to "https://p/a.jpg")),
            circle["members"]
        )
    }

    @Test
    fun `the owner's record leaves out a blank name and a non-https photo`() {
        val record = CircleWritePlan.memberRecord(
            com.example.guardband.data.model.CircleRole.WEARER, now, inviteCode = null, name = "  ", photoUrl = "http://p/a.jpg"
        )
        assertEquals(mapOf("role" to "wearer", "joinedAt" to now), record)
    }

    @Test
    fun `a long name is cut to what the rules accept`() {
        val record = CircleWritePlan.memberRecord(
            com.example.guardband.data.model.CircleRole.GUARDIAN, now, "ABCD2345", "a".repeat(150), null
        )
        assertEquals(CircleWritePlan.MAX_MEMBER_NAME, (record["name"] as String).length)
        assertEquals("ABCD2345", record["inviteCode"])
    }

    @Test
    fun `a chosen display name goes into the member record, tidied`() {
        val record = CircleWritePlan.memberRecord(
            com.example.guardband.data.model.CircleRole.GUARDIAN, now, "ABCD2345", "Alberto Cruz", null,
            displayName = " Big  Al "
        )
        assertEquals("Big Al", record["displayName"])
    }

    @Test
    fun `no display name, or one the app would not store, is left out`() {
        val none = CircleWritePlan.memberRecord(
            com.example.guardband.data.model.CircleRole.GUARDIAN, now, "ABCD2345", "Ana", null
        )
        val tooLong = CircleWritePlan.memberRecord(
            com.example.guardband.data.model.CircleRole.GUARDIAN, now, "ABCD2345", "Ana", null,
            displayName = "a".repeat(21)
        )
        assertEquals(false, none.containsKey("displayName"))
        assertEquals(false, tooLong.containsKey("displayName"))
    }

    @Test
    fun `a new Circle carries its wearer's display name`() {
        val plan = CircleWritePlan.creation("bandW0001", "uid-w", "Ana Cruz", null, now, ownerDisplayName = "Bunso")
        @Suppress("UNCHECKED_CAST")
        val circle = plan["circles/bandW0001"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val members = circle["members"] as Map<String, Map<String, Any>>
        assertEquals("Bunso", members.getValue("uid-w")["displayName"])
    }

    @Test
    fun `a deletion removes the Circle, every list entry, each guardian's access and the invite`() {
        val plan = CircleWritePlan.deletion(
            CircleWritePlan.Existing(
                circleId = "bandW0001",
                ownerUid = "uid-w",
                bandId = "bandW0001",
                memberUids = listOf("uid-w", "uid-g1", "uid-g2"),
                activeInvite = "ABCD2345"
            )
        )
        assertEquals(
            mapOf(
                "circles/bandW0001" to null,
                "circlePhones/bandW0001" to null,
                "userCircles/uid-w/bandW0001" to null,
                "userCircles/uid-g1/bandW0001" to null,
                "deviceViewers/bandW0001/uid-g1/bandW0001" to null,
                "userCircles/uid-g2/bandW0001" to null,
                "deviceViewers/bandW0001/uid-g2/bandW0001" to null,
                "invites/ABCD2345" to null
            ),
            plan
        )
    }

    @Test
    fun `a deletion with no band or invite touches neither`() {
        val plan = CircleWritePlan.deletion(
            CircleWritePlan.Existing("c-old", "uid-w", bandId = null, memberUids = listOf("uid-w", "uid-g"), activeInvite = null)
        )
        assertEquals(
            setOf("circles/c-old", "circlePhones/c-old", "userCircles/uid-w/c-old", "userCircles/uid-g/c-old"),
            plan.keys
        )
    }

    // ── Batch B (2026-12-10): the shared number and primary guardians ──────────

    @Test
    fun `a join carries the guardian's number for the wearer when it has one`() {
        val record = mapOf<String, Any>("role" to "guardian")
        val plan = CircleWritePlan.join("bandW0001", "bandW0001", "uid-g", 2L, record, "+639171234567")
        assertEquals(
            mapOf(
                "circles/bandW0001/members/uid-g" to record,
                "circles/bandW0001/memberCount" to 3L,
                "userCircles/uid-g/bandW0001" to true,
                "deviceViewers/bandW0001/uid-g/bandW0001" to true,
                "circlePhones/bandW0001/uid-g" to "+639171234567"
            ),
            plan
        )
    }

    @Test
    fun `a join with no number shares none`() {
        val plan = CircleWritePlan.join("c", "b", "uid-g", 1L, mapOf("role" to "guardian"), phone = null)
        assertFalse(plan.keys.any { it.startsWith("circlePhones/") })
    }

    @Test
    fun `a removal takes the membership, the access, the number and the member's slot`() {
        val plan = CircleWritePlan.membershipRemoval(
            circleId = "bandW0001",
            bandId = "bandW0001",
            currentCount = 3L,
            memberUid = "uid-g",
            primarySlots = mapOf("0" to "uid-x", "2" to "uid-g")
        )
        assertEquals(
            mapOf(
                "circles/bandW0001/members/uid-g" to null,
                "circles/bandW0001/memberCount" to 2L,
                "userCircles/uid-g/bandW0001" to null,
                "deviceViewers/bandW0001/uid-g/bandW0001" to null,
                "circlePhones/bandW0001/uid-g" to null,
                "circles/bandW0001/primaryGuardians/2" to null
            ),
            plan
        )
    }

    @Test
    fun `a removal of a member who is not primary touches no slot`() {
        val plan = CircleWritePlan.membershipRemoval("c", "b", 2L, "uid-g", mapOf("0" to "uid-x"))
        assertFalse(plan.keys.any { it.contains("primaryGuardians") })
        assertTrue(plan.containsKey("circlePhones/c/uid-g"))
    }

    @Test
    fun `making a guardian primary takes the first free slot`() {
        assertEquals(
            mapOf("circles/c/primaryGuardians/0" to "uid-a"),
            CircleWritePlan.primaryChange("c", emptyMap(), "uid-a", primary = true)
        )
        assertEquals(
            mapOf("circles/c/primaryGuardians/1" to "uid-b"),
            CircleWritePlan.primaryChange("c", mapOf("0" to "uid-a", "2" to "uid-c"), "uid-b", primary = true)
        )
    }

    @Test
    fun `a fourth primary has no slot, and one already primary changes nothing`() {
        val full = mapOf("0" to "uid-a", "1" to "uid-b", "2" to "uid-c")
        assertNull(CircleWritePlan.primaryChange("c", full, "uid-d", primary = true))
        assertEquals(emptyMap<String, Any?>(), CircleWritePlan.primaryChange("c", full, "uid-b", primary = true))
    }

    @Test
    fun `clearing deletes every slot naming the guardian, and nothing when none does`() {
        assertEquals(
            mapOf("circles/c/primaryGuardians/1" to null),
            CircleWritePlan.primaryChange("c", mapOf("0" to "uid-a", "1" to "uid-b"), "uid-b", primary = false)
        )
        assertEquals(emptyMap<String, Any?>(), CircleWritePlan.primaryChange("c", mapOf("0" to "uid-a"), "uid-z", primary = false))
    }

    @Test
    fun `primary uids come in slot order, ignoring anything outside the three slots`() {
        assertEquals(
            listOf("uid-a", "uid-c"),
            CircleWritePlan.primaryUids(mapOf("2" to "uid-c", "0" to "uid-a", "7" to "uid-z"))
        )
    }
}
