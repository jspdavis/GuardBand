package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            setOf("circles/c-old", "userCircles/uid-w/c-old", "userCircles/uid-g/c-old"),
            plan.keys
        )
    }
}
