package com.example.guardband.ui.bandviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 3D band's motion: drags, the coast after a release (its direction,
 * distance, cap and limits), the double-tap's zoom toggle, a pinch, a reset
 * and the "remove animations" setting. Pure; frame times are passed in.
 */
class ModelMotionTest {

    private fun motion() = ModelMotion(
        defaultYaw = 1f,
        defaultPitch = 0.2f,
        maxPitch = 1.25f,
        minZoom = 0.75f,
        maxZoom = 2.2f
    )

    /** Steps every 16 ms for [ms] milliseconds; returns how many steps moved it. */
    private fun ModelMotion.run(ms: Long, start: Long = 0L): Int {
        var moved = 0
        var t = start
        while (t <= start + ms * MS) {
            if (step(t)) moved++
            t += 16 * MS
        }
        return moved
    }

    // ── Drag ──────────────────────────────────────────────────────────────────

    @Test
    fun `a drag turns and tilts it, the tilt within its limits`() {
        val m = motion()
        m.rotateBy(0.5f, 0.1f)
        assertEquals(1.5f, m.yaw, EPS)
        assertEquals(0.3f, m.pitch, EPS)

        m.rotateBy(0f, 5f)
        assertEquals(1.25f, m.pitch, EPS)
        m.rotateBy(0f, -10f)
        assertEquals(-1.25f, m.pitch, EPS)
    }

    @Test
    fun `nothing moves without a release or a toggle`() {
        val m = motion()
        m.rotateBy(0.5f, 0f)
        assertFalse(m.isMoving)
        assertFalse(m.step(0L))
    }

    // ── The coast ─────────────────────────────────────────────────────────────

    @Test
    fun `a release keeps it turning the same way, slowing to a stop`() {
        val m = motion()
        m.release(2f, 0f, animationsEnabled = true)
        assertTrue(m.isCoasting)

        var last = m.yaw
        var lastGain = Float.MAX_VALUE
        var t = 0L
        repeat(10) {
            assertTrue(m.step(t))
            val gain = m.yaw - last
            assertTrue("turns the way it was going", gain > 0f)
            assertTrue("and slows down", gain <= lastGain + EPS)
            lastGain = gain
            last = m.yaw
            t += 16 * MS
        }

        m.run(3_000, start = t)
        assertFalse(m.isMoving)
    }

    @Test
    fun `it coasts about speed times the time constant`() {
        val m = motion()
        m.release(2f, 0f, animationsEnabled = true)
        m.run(3_000)
        val expected = 2f * ModelMotion.COAST_TIME_CONSTANT_S
        // Stops a touch early, once under the stop speed.
        assertEquals(expected, m.yaw - 1f, 0.02f)
    }

    @Test
    fun `a release to the left coasts left`() {
        val m = motion()
        m.release(-2f, 0f, animationsEnabled = true)
        m.run(3_000)
        assertTrue(m.yaw < 1f)
    }

    @Test
    fun `a harder flick coasts further, but never past the cap`() {
        val gentle = motion().apply { release(1f, 0f, true); run(3_000) }
        val hard = motion().apply { release(3f, 0f, true); run(3_000) }
        val wild = motion().apply { release(500f, 0f, true); run(3_000) }

        assertTrue(hard.yaw > gentle.yaw)
        val most = ModelMotion.MAX_COAST_RAD_PER_S * ModelMotion.COAST_TIME_CONSTANT_S
        assertEquals(most, wild.yaw - 1f, 0.02f)
    }

    @Test
    fun `a finger that stopped before lifting does not coast`() {
        val m = motion()
        m.release(ModelMotion.MIN_COAST_RAD_PER_S / 2, 0f, animationsEnabled = true)
        assertFalse(m.isMoving)
    }

    @Test
    fun `a tilt coasts too, and stops at its limit`() {
        val m = motion()
        m.release(0f, 4f, animationsEnabled = true)
        m.run(3_000)
        assertTrue(m.pitch > 0.2f)
        assertTrue(m.pitch <= 1.25f)

        val atLimit = motion()
        atLimit.rotateBy(0f, 5f)
        atLimit.release(0f, 4f, animationsEnabled = true)
        assertFalse("nowhere to go", atLimit.isMoving)
    }

    @Test
    fun `a finger down catches a coast where it is`() {
        val m = motion()
        m.release(3f, 0f, animationsEnabled = true)
        m.step(0L)
        m.step(16 * MS)
        val caught = m.yaw
        m.hold()
        assertFalse(m.step(32 * MS))
        assertEquals(caught, m.yaw, EPS)
    }

    @Test
    fun `a stalled frame does not make it jump`() {
        val m = motion()
        m.release(5f, 0f, animationsEnabled = true)
        m.step(0L)
        val before = m.yaw
        m.step(2_000 * MS)
        assertTrue(m.yaw - before <= 5f * ModelMotion.MAX_STEP_S + EPS)
    }

    @Test
    fun `no coast with animations off`() {
        val m = motion()
        m.release(3f, 0f, animationsEnabled = false)
        assertFalse(m.isMoving)
        assertEquals(1f, m.yaw, EPS)
    }

    // ── Zoom ──────────────────────────────────────────────────────────────────

    @Test
    fun `a double-tap eases in, and the next one eases back out`() {
        val m = motion()
        assertFalse(m.isZoomedIn)

        m.toggleZoom(animationsEnabled = true)
        assertTrue("counts as zoomed in at once", m.isZoomedIn)
        m.step(0L)
        val early = m.zoom
        assertTrue(early > 1f && early < ModelMotion.ZOOMED_IN)
        m.run(500, start = 16 * MS)
        assertEquals(ModelMotion.ZOOMED_IN, m.zoom, EPS)
        assertFalse(m.isMoving)

        m.toggleZoom(animationsEnabled = true)
        m.run(500)
        assertEquals(1f, m.zoom, EPS)
        assertFalse(m.isZoomedIn)
    }

    @Test
    fun `the zoom eases out, quick then slow`() {
        val m = motion()
        m.toggleZoom(animationsEnabled = true)
        val zooms = mutableListOf<Float>()
        var t = 0L
        while (m.isMoving) {
            m.step(t)
            zooms += m.zoom
            t += 16 * MS
        }
        val gains = zooms.zipWithNext { a, b -> b - a }
        assertTrue(gains.first() > gains.last())
        assertTrue(gains.all { it >= 0f })
    }

    @Test
    fun `pinched in, a double-tap zooms out, and pinched out, it zooms in`() {
        val m = motion()
        m.scaleBy(1.5f)
        m.toggleZoom(animationsEnabled = false)
        assertEquals(1f, m.zoom, EPS)

        m.scaleBy(0.8f)
        m.toggleZoom(animationsEnabled = false)
        assertEquals(ModelMotion.ZOOMED_IN, m.zoom, EPS)
    }

    @Test
    fun `a pinch stops a zoom on its way and stays within limits`() {
        val m = motion()
        m.toggleZoom(animationsEnabled = true)
        m.step(0L)
        m.scaleBy(100f)
        assertFalse(m.isMoving)
        assertEquals(2.2f, m.zoom, EPS)
        m.scaleBy(0.001f)
        assertEquals(0.75f, m.zoom, EPS)
    }

    @Test
    fun `with animations off the zoom changes at once`() {
        val m = motion()
        m.toggleZoom(animationsEnabled = false)
        assertFalse(m.isMoving)
        assertEquals(ModelMotion.ZOOMED_IN, m.zoom, EPS)
    }

    @Test
    fun `a coast and a zoom run together`() {
        val m = motion()
        m.release(2f, 0f, animationsEnabled = true)
        m.toggleZoom(animationsEnabled = true)
        m.run(1_000)
        assertTrue(m.yaw > 1f)
        assertEquals(ModelMotion.ZOOMED_IN, m.zoom, EPS)
    }

    // ── Reset ─────────────────────────────────────────────────────────────────

    @Test
    fun `a reset puts it front-facing at 1x with nothing moving`() {
        val m = motion()
        m.rotateBy(2f, 0.5f)
        m.release(3f, 1f, animationsEnabled = true)
        m.toggleZoom(animationsEnabled = true)
        m.step(0L)

        m.reset()

        assertFalse(m.isMoving)
        assertEquals(1f, m.yaw, EPS)
        assertEquals(0.2f, m.pitch, EPS)
        assertEquals(1f, m.zoom, EPS)
    }

    private companion object {
        const val EPS = 1e-4f
        const val MS = 1_000_000L
    }
}
