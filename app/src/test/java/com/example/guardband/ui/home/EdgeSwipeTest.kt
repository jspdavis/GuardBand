package com.example.guardband.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The edge swipe between tabs: where it may start (the strip, inside the
 * system's Back zone, only toward a tab that exists), when it is claimed (a
 * tap, a scroll and an outward drag never are), and when letting go changes
 * tab. Pure; positions are pixels.
 */
class EdgeSwipeTest {

    /** A 1000 px wide window, a 60 px strip, 10 px slop, 200 px to commit. */
    private fun swipe() = EdgeSwipe(zonePx = 60f, slopPx = 10f, commitPx = 200f, flingPxPerS = 1000f)

    private fun EdgeSwipe.downAt(
        x: Float,
        leftInset: Int = 0,
        rightInset: Int = 0,
        hasPrevious: Boolean = true,
        hasNext: Boolean = true
    ) = down(x, 500f, WIDTH, leftInset, rightInset, hasPrevious, hasNext)

    // ── Where it may start ────────────────────────────────────────────────────

    @Test
    fun `it starts only in the strip at either edge`() {
        assertEquals(EdgeSwipe.Edge.LEFT, swipe().apply { downAt(5f) }.edge)
        assertEquals(EdgeSwipe.Edge.RIGHT, swipe().apply { downAt(995f) }.edge)
        assertFalse(swipe().downAt(60f))
        assertFalse(swipe().downAt(500f))
        assertFalse(swipe().downAt(940f))
    }

    @Test
    fun `the strip starts inside the system's Back zone`() {
        // A 40 px gesture inset each side: the system's Back owns 0-40 and 960-1000.
        assertFalse(swipe().downAt(20f, leftInset = 40, rightInset = 40))
        assertFalse(swipe().downAt(980f, leftInset = 40, rightInset = 40))
        assertTrue(swipe().downAt(45f, leftInset = 40, rightInset = 40))
        assertTrue(swipe().downAt(955f, leftInset = 40, rightInset = 40))
        assertFalse(swipe().downAt(105f, leftInset = 40, rightInset = 40))
    }

    @Test
    fun `no tab beyond the edge, no swipe from it`() {
        assertFalse(swipe().downAt(5f, hasPrevious = false))
        assertFalse(swipe().downAt(995f, hasNext = false))
    }

    // ── When it is claimed ────────────────────────────────────────────────────

    @Test
    fun `an inward sideways drag is claimed, then followed`() {
        val s = swipe()
        s.downAt(995f)
        assertEquals(EdgeSwipe.Move.PASS, s.move(990f, 500f))
        assertEquals(EdgeSwipe.Move.CLAIM, s.move(975f, 502f))
        assertTrue(s.claimed)
        assertEquals(EdgeSwipe.Move.DRAG, s.move(900f, 520f))
        assertEquals(95f, s.inwardPx, 0.01f)
    }

    @Test
    fun `a scroll starting in the strip is never claimed`() {
        val s = swipe()
        s.downAt(5f)
        assertEquals(EdgeSwipe.Move.PASS, s.move(12f, 530f))
        assertFalse(s.isTracking)
        assertEquals(EdgeSwipe.Move.PASS, s.move(200f, 530f))
        assertFalse(s.claimed)
    }

    @Test
    fun `a diagonal drag is not sideways enough`() {
        val s = swipe()
        s.downAt(5f)
        assertEquals(EdgeSwipe.Move.PASS, s.move(25f, 515f))
        assertFalse(s.claimed)
    }

    @Test
    fun `an outward drag lets go`() {
        val s = swipe()
        s.downAt(50f)
        assertEquals(EdgeSwipe.Move.PASS, s.move(30f, 500f))
        assertFalse(s.isTracking)
    }

    @Test
    fun `a tap in the strip is left alone`() {
        val s = swipe()
        s.downAt(5f)
        assertEquals(EdgeSwipe.Move.PASS, s.move(7f, 501f))
        assertNull(s.up(0f))
        assertFalse(s.claimed)
    }

    // ── Letting go ────────────────────────────────────────────────────────────

    @Test
    fun `far enough changes tab from that edge`() {
        val s = swipe()
        s.downAt(995f)
        s.move(970f, 500f)
        s.move(780f, 500f)
        assertEquals(EdgeSwipe.Edge.RIGHT, s.up(0f))
        assertFalse(s.isTracking)
    }

    @Test
    fun `short and slow springs back`() {
        val s = swipe()
        s.downAt(5f)
        s.move(30f, 500f)
        s.move(100f, 500f)
        assertNull(s.up(200f))
    }

    @Test
    fun `a short inward flick changes tab`() {
        val s = swipe()
        s.downAt(5f)
        s.move(30f, 500f)
        s.move(80f, 500f)
        assertEquals(EdgeSwipe.Edge.LEFT, s.up(1500f))
    }

    @Test
    fun `a flick back outward springs back`() {
        val s = swipe()
        s.downAt(995f)
        s.move(970f, 500f)
        s.move(900f, 500f)
        assertNull(s.up(1500f))
    }

    @Test
    fun `a reset forgets the touch`() {
        val s = swipe()
        s.downAt(995f)
        s.move(970f, 500f)
        s.reset()
        assertFalse(s.isTracking)
        assertNull(s.up(-5000f))
    }

    // ── Which tab ─────────────────────────────────────────────────────────────

    @Test
    fun `the right edge goes to the next tab, the left edge to the previous`() {
        val right = EdgeSwipe.Edge.RIGHT
        val left = EdgeSwipe.Edge.LEFT
        assertEquals(HomeDestinations.CONTACTS, EdgeSwipe.tabBeyond(HomeDestinations.TRACK, right))
        assertEquals(HomeDestinations.DEVICE, EdgeSwipe.tabBeyond(HomeDestinations.CONTACTS, right))
        assertEquals(HomeDestinations.CONTACTS, EdgeSwipe.tabBeyond(HomeDestinations.DEVICE, left))
        assertEquals(HomeDestinations.TRACK, EdgeSwipe.tabBeyond(HomeDestinations.CONTACTS, left))
    }

    @Test
    fun `no wrap-around, and nothing from a pushed screen`() {
        assertNull(EdgeSwipe.tabBeyond(HomeDestinations.TRACK, EdgeSwipe.Edge.LEFT))
        assertNull(EdgeSwipe.tabBeyond(HomeDestinations.DEVICE, EdgeSwipe.Edge.RIGHT))
        assertNull(EdgeSwipe.tabBeyond(HomeDestinations.SETTINGS, EdgeSwipe.Edge.RIGHT))
    }

    private companion object {
        const val WIDTH = 1000
    }
}
