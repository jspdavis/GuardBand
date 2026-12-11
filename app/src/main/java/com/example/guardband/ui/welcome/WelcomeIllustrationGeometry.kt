package com.example.guardband.ui.welcome

import kotlin.math.min

/**
 * Where the Welcome picture's parts go, for a view of a given size (pure, so
 * it is tested without a Canvas). Matches the Stitch mockup: the map fills
 * the view down to its centre line, then curves away (CSS rounded-bl-full),
 * so its lower edge is a circle centred on the right edge, with the rim
 * near the bottom of the view and three photo pins on the map.
 *
 * The circle is as wide as the view, unless the view is too short for that:
 * then it shrinks so the highest pin and its halo still fit
 * ([MIN_VISIBLE_RADII]). Pins are placed in units of the radius, measured
 * from the circle's centre, so they stay on the map at every size.
 */
object WelcomeIllustrationGeometry {

    /** How much of the circle, in radii, must stay inside the view's height. */
    const val MIN_VISIBLE_RADII = 1.5f

    /** A pin's halo, as a multiple of the pin's radius (the mockup's still ring). */
    const val HALO_SCALE = 1.17f

    data class Circle(val centerX: Float, val centerY: Float, val radius: Float)

    data class Pin(
        val face: Face,
        val centerX: Float,
        val centerY: Float,
        val radius: Float
    )

    /** Which photo a pin shows; [GREYED] is drawn without colour, as in the mockup. */
    enum class Face(val greyed: Boolean) { FIRST(false), SECOND(false), THIRD(true) }

    /** A pin's place and size in units of the circle's radius. */
    private data class PinSpec(val face: Face, val dx: Float, val dy: Float, val radius: Float)

    private val PINS = listOf(
        PinSpec(Face.FIRST, dx = -0.697f, dy = 0.105f, radius = 0.123f),
        PinSpec(Face.SECOND, dx = -0.244f, dy = -0.249f, radius = 0.103f),
        PinSpec(Face.THIRD, dx = -0.272f, dy = 0.356f, radius = 0.072f)
    )

    /**
     * The circle for a [width] by [height] view, keeping [bottomPadding]
     * clear below it for the rim's glow.
     */
    fun circle(width: Float, height: Float, bottomPadding: Float): Circle {
        val radius = min(width, (height - bottomPadding) / MIN_VISIBLE_RADII).coerceAtLeast(0f)
        return Circle(
            centerX = width,
            centerY = height - bottomPadding - radius,
            radius = radius
        )
    }

    fun pins(circle: Circle): List<Pin> = PINS.map { spec ->
        Pin(
            face = spec.face,
            centerX = circle.centerX + spec.dx * circle.radius,
            centerY = circle.centerY + spec.dy * circle.radius,
            radius = spec.radius * circle.radius
        )
    }
}
