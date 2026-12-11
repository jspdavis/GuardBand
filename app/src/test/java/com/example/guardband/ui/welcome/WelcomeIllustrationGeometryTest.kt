package com.example.guardband.ui.welcome

import com.example.guardband.ui.welcome.WelcomeIllustrationGeometry.HALO_SCALE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * The Welcome picture's layout: the circle hugs the right edge and the
 * bottom, and every pin, halo included, stays on the map and on screen,
 * on a tall phone and a short one.
 */
class WelcomeIllustrationGeometryTest {

    private val padding = 36f

    @Test
    fun `on a tall view the circle is as wide as the view, centred on its right edge`() {
        val circle = WelcomeIllustrationGeometry.circle(width = 1080f, height = 1700f, bottomPadding = padding)

        assertEquals(1080f, circle.radius, 0.01f)
        assertEquals(1080f, circle.centerX, 0.01f)
        assertEquals(1700f - padding, circle.centerY + circle.radius, 0.01f)
    }

    @Test
    fun `on a short view the circle shrinks so enough of it shows`() {
        val circle = WelcomeIllustrationGeometry.circle(width = 1080f, height = 900f, bottomPadding = padding)

        assertTrue(circle.radius < 1080f)
        assertEquals(900f - padding, circle.centerY + circle.radius, 0.01f)
        assertTrue(circle.centerY >= circle.radius * 0.5f - 0.01f)
    }

    @Test
    fun `every pin and its halo is inside the circle and the view`() {
        for ((width, height) in listOf(1080f to 1700f, 1080f to 900f, 720f to 600f, 1440f to 2400f)) {
            val circle = WelcomeIllustrationGeometry.circle(width, height, padding)
            val pins = WelcomeIllustrationGeometry.pins(circle)
            assertEquals(3, pins.size)
            for (pin in pins) {
                val halo = pin.radius * HALO_SCALE
                val fromCentre = hypot(pin.centerX - circle.centerX, pin.centerY - circle.centerY)
                assertTrue("$width x $height ${pin.face}: on the map", fromCentre + halo < circle.radius)
                assertTrue("$width x $height ${pin.face}: below the top", pin.centerY - halo > 0f)
                assertTrue("$width x $height ${pin.face}: right of the left edge", pin.centerX - halo > 0f)
            }
        }
    }

    @Test
    fun `only the third photo is greyed, as in the mockup`() {
        val greyed = WelcomeIllustrationGeometry.Face.values().filter { it.greyed }

        assertEquals(listOf(WelcomeIllustrationGeometry.Face.THIRD), greyed)
    }

    @Test
    fun `a view with no size draws nothing rather than a negative circle`() {
        val circle = WelcomeIllustrationGeometry.circle(width = 0f, height = 0f, bottomPadding = padding)

        assertEquals(0f, circle.radius, 0f)
    }
}
