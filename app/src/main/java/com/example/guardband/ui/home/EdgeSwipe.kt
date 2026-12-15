package com.example.guardband.ui.home

import kotlin.math.abs

/**
 * The edge swipe between tabs (2026-12-15): a finger that goes down in a
 * narrow strip at the screen's left or right edge and moves inward, clearly
 * sideways, changes tab. From the right edge, swiping left goes to the next
 * tab (Track → Safety → Device); from the left edge, swiping right goes back.
 * Only that strip: a drag anywhere else is the map's, the list's or the band's.
 *
 * **The strip starts inside the system's Back zone**, not over it: on a phone
 * with gesture navigation the system takes a swipe from the very edge as Back
 * before the app sees it, so the strip is laid just inside that zone (its
 * width is the system's gesture inset, 0 with three-button navigation).
 *
 * Pure: positions are pixels in the window, passed in, so every rule is a
 * JVM test. [HomeActivity] decides when it may start (a tab on screen, the
 * gate open, Track's switcher closed), feeds it touches, and draws the drag.
 *
 * A tap in the strip is never taken: the gesture is claimed only once the
 * finger has moved past [slopPx], more sideways ([SIDEWAYS_RATIO]) than up or
 * down, and inward. Moving up or down first, or outward, lets it go for good.
 * Once claimed, letting go past [commitPx], or flicking inward at
 * [flingPxPerS] or more, changes tab; anything less springs back.
 */
internal class EdgeSwipe(
    private val zonePx: Float,
    private val slopPx: Float,
    private val commitPx: Float,
    private val flingPxPerS: Float
) {
    enum class Edge { LEFT, RIGHT }

    enum class Move {
        /** Not ours, or not yet: the touch goes to the screen as usual. */
        PASS,
        /** Ours from now on: cancel the screen's touch, start the drag. */
        CLAIM,
        /** Ours: follow the finger. */
        DRAG
    }

    /** The edge the current touch started at, while it may still be ours. */
    var edge: Edge? = null
        private set
    var claimed: Boolean = false
        private set

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f

    val isTracking: Boolean get() = edge != null

    /**
     * How far the finger has moved inward since it went down (px, never
     * negative), for drawing the drag.
     */
    val inwardPx: Float get() = when (edge) {
        Edge.LEFT -> (lastX - downX).coerceAtLeast(0f)
        Edge.RIGHT -> (downX - lastX).coerceAtLeast(0f)
        null -> 0f
    }

    /**
     * A finger went down at ([x], [y]) in a window [width] wide whose system
     * Back zones are [leftInsetPx] and [rightInsetPx]. Tracks it only when it
     * is in a strip with a tab beyond it ([hasPrevious] for the left edge,
     * [hasNext] for the right). Returns whether it is tracked.
     */
    fun down(
        x: Float,
        y: Float,
        width: Int,
        leftInsetPx: Int,
        rightInsetPx: Int,
        hasPrevious: Boolean,
        hasNext: Boolean
    ): Boolean {
        reset()
        val leftStart = leftInsetPx.toFloat()
        val rightEnd = (width - rightInsetPx).toFloat()
        edge = when {
            hasPrevious && x >= leftStart && x < leftStart + zonePx -> Edge.LEFT
            hasNext && x <= rightEnd && x > rightEnd - zonePx -> Edge.RIGHT
            else -> null
        }
        downX = x
        downY = y
        lastX = x
        return edge != null
    }

    /** The finger moved to ([x], [y]). */
    fun move(x: Float, y: Float): Move {
        val edge = edge ?: return Move.PASS
        lastX = x
        if (claimed) return Move.DRAG
        val dx = x - downX
        val dy = y - downY
        val inward = if (edge == Edge.LEFT) dx else -dx
        return when {
            abs(dy) > slopPx && abs(dy) * SIDEWAYS_RATIO > abs(dx) -> letGo()
            -inward > slopPx -> letGo()
            inward > slopPx && abs(dx) > abs(dy) * SIDEWAYS_RATIO -> {
                claimed = true
                Move.CLAIM
            }
            else -> Move.PASS
        }
    }

    /**
     * The finger lifted, moving at [velocityXPerS] (px a second, positive to
     * the right). Returns the edge to change tab from, or null to spring back.
     */
    fun up(velocityXPerS: Float): Edge? {
        val edge = edge
        val wasClaimed = claimed
        val inward = inwardPx
        reset()
        if (edge == null || !wasClaimed) return null
        val inwardVelocity = if (edge == Edge.LEFT) velocityXPerS else -velocityXPerS
        val flung = inwardVelocity >= flingPxPerS && inward >= slopPx
        return if (inward >= commitPx || flung) edge else null
    }

    /** A cancel, a second finger before the claim, or a new touch. */
    fun reset() {
        edge = null
        claimed = false
    }

    private fun letGo(): Move {
        reset()
        return Move.PASS
    }

    companion object {
        /** Sideways must beat up-and-down by this much, so a scroll is never a swipe. */
        const val SIDEWAYS_RATIO = 1.5f

        /**
         * The tab beyond [tab] from [edge]: the next one from the right edge,
         * the previous one from the left, or null at the end of the bar (no
         * wrap-around) or for a screen that is not a tab.
         */
        fun tabBeyond(tab: String, edge: Edge): String? {
            val index = HomeDestinations.TABS.indexOf(tab)
            if (index < 0) return null
            return HomeDestinations.TABS.getOrNull(if (edge == Edge.RIGHT) index + 1 else index - 1)
        }
    }
}
