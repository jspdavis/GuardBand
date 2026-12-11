package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which promotions to primary guardian are new to this phone (Batch A, 2026-12-11). */
class PrimaryPromotionsTest {

    private val me = "me"

    private fun circle(id: String, primaries: List<String> = emptyList(), owner: String = "owner-$id") =
        Circle(id = id, ownerUid = owner, ownerName = "Ana Cruz", bandId = id, primaryUids = primaries)

    @Test
    fun `a new promotion is reported and seen`() {
        val step = PrimaryPromotions.step(me, listOf(circle("a", listOf(me))), seen = emptySet())

        assertEquals(listOf("a"), step.promoted.map { it.id })
        assertEquals(setOf("a"), step.seen)
    }

    @Test
    fun `a promotion already seen is not reported again`() {
        val step = PrimaryPromotions.step(me, listOf(circle("a", listOf(me))), seen = setOf("a"))

        assertTrue(step.promoted.isEmpty())
        assertEquals(setOf("a"), step.seen)
    }

    @Test
    fun `losing primary drops the mark, so a later promotion is new again`() {
        val demoted = PrimaryPromotions.step(me, listOf(circle("a")), seen = setOf("a"))
        assertTrue(demoted.promoted.isEmpty())
        assertEquals(emptySet<String>(), demoted.seen)

        val again = PrimaryPromotions.step(me, listOf(circle("a", listOf(me))), demoted.seen)
        assertEquals(listOf("a"), again.promoted.map { it.id })
    }

    @Test
    fun `leaving the Circle drops the mark too`() {
        val step = PrimaryPromotions.step(me, emptyList(), seen = setOf("a"))

        assertEquals(emptySet<String>(), step.seen)
    }

    @Test
    fun `a supporting guardian is not reported`() {
        val step = PrimaryPromotions.step(me, listOf(circle("a", listOf("someone-else"))), seen = emptySet())

        assertTrue(step.promoted.isEmpty())
        assertEquals(emptySet<String>(), step.seen)
    }

    @Test
    fun `several at once are all reported, in order, and all seen`() {
        val step = PrimaryPromotions.step(
            me,
            listOf(circle("a", listOf(me)), circle("b"), circle("c", listOf("x", me))),
            seen = emptySet()
        )

        assertEquals(listOf("a", "c"), step.promoted.map { it.id })
        assertEquals(setOf("a", "c"), step.seen)
    }

    @Test
    fun `only the new one of several is reported`() {
        val step = PrimaryPromotions.step(
            me,
            listOf(circle("a", listOf(me)), circle("c", listOf(me))),
            seen = setOf("a")
        )

        assertEquals(listOf("c"), step.promoted.map { it.id })
        assertEquals(setOf("a", "c"), step.seen)
    }

    @Test
    fun `the account's own Circle never counts`() {
        val step = PrimaryPromotions.step(me, listOf(circle("mine", listOf(me), owner = me)), seen = emptySet())

        assertTrue(step.promoted.isEmpty())
        assertEquals(emptySet<String>(), step.seen)
    }

    @Test
    fun `no account changes nothing`() {
        val step = PrimaryPromotions.step(null, listOf(circle("a", listOf(me))), seen = setOf("z"))

        assertTrue(step.promoted.isEmpty())
        assertEquals(setOf("z"), step.seen)
    }
}
