package com.example.guardband.ui.bandviewer

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * The 3D band's pose over time (2026-12-15): its turn ([yaw]), its tilt
 * ([pitch]) and its [zoom], plus the two things that move it without a
 * finger on it:
 *
 * - **The coast.** Let go of a drag while it is still moving and the band
 *   carries on turning that way, slowing smoothly to a stop
 *   (`v·e^(−t/τ)`, τ = [COAST_TIME_CONSTANT_S]), so it travels about
 *   `v·τ` further: a gentle flick a few degrees, a hard one at most
 *   [MAX_COAST_RAD_PER_S]`·τ`. A tilt coasts too, and stops at its limit.
 * - **The zoom toggle.** A double-tap eases the zoom in to [ZOOMED_IN] or
 *   back out to 1× over [ZOOM_DURATION_NANOS] (ease-out cubic).
 *
 * Pure: no Android, so every rule is unit-tested. [ModelBandView] feeds it
 * touches and frame times, and draws what it says. Times are a frame
 * clock's nanoseconds; the first step after a still spell counts as one
 * 60 fps frame, and a step never covers more than [MAX_STEP_S], so a
 * stalled frame does not make the band jump.
 *
 * With animations off ([animationsEnabled] false: the phone's "Remove
 * animations"), there is no coast and the zoom changes at once.
 */
internal class ModelMotion(
    private val defaultYaw: Float,
    private val defaultPitch: Float,
    private val maxPitch: Float,
    private val minZoom: Float,
    private val maxZoom: Float
) {
    var yaw: Float = defaultYaw
        private set
    var pitch: Float = defaultPitch
        private set
    var zoom: Float = 1f
        private set

    /** Radians a second, while coasting. */
    private var yawVelocity = 0f
    private var pitchVelocity = 0f

    private var zoomFrom = 1f
    private var zoomTo = 1f
    /** Set by the first step after a toggle, so any frame clock works. */
    private var zoomStartNanos: Long? = null
    private var zooming = false

    private var lastStepNanos: Long? = null

    val isCoasting: Boolean get() = yawVelocity != 0f || pitchVelocity != 0f

    /** Something will still change on the next [step]: keep drawing. */
    val isMoving: Boolean get() = isCoasting || zooming

    /** Whether a double-tap would zoom out rather than in. */
    val isZoomedIn: Boolean get() = (if (zooming) zoomTo else zoom) > ZOOMED_IN_THRESHOLD

    /** A finger is down: a coast stops where it is (a zoom carries on). */
    fun hold() {
        yawVelocity = 0f
        pitchVelocity = 0f
    }

    /** A drag moved the band by this much. */
    fun rotateBy(dYaw: Float, dPitch: Float) {
        hold()
        yaw += dYaw
        pitch = (pitch + dPitch).coerceIn(-maxPitch, maxPitch)
    }

    /**
     * The drag ended moving at this speed (radians a second): coast, unless it
     * was too slow to mean it or animations are off. A faster one is capped.
     */
    fun release(yawRadPerS: Float, pitchRadPerS: Float, animationsEnabled: Boolean) {
        hold()
        if (!animationsEnabled) return
        val speed = hypot(yawRadPerS, pitchRadPerS)
        if (speed < MIN_COAST_RAD_PER_S) return
        val cap = if (speed > MAX_COAST_RAD_PER_S) MAX_COAST_RAD_PER_S / speed else 1f
        yawVelocity = yawRadPerS * cap
        pitchVelocity = pitchRadPerS * cap
        // A tilt already at its limit has nowhere to coast.
        if (atPitchLimit(pitchVelocity)) pitchVelocity = 0f
    }

    /** A pinch: zooms at once, within limits, and ends a zoom on its way. */
    fun scaleBy(factor: Float) {
        zooming = false
        zoomStartNanos = null
        zoom = (zoom * factor).coerceIn(minZoom, maxZoom)
    }

    /** A double-tap: in to [ZOOMED_IN] when at about 1× or less, else back out to 1×. */
    fun toggleZoom(animationsEnabled: Boolean) {
        val target = if (isZoomedIn) 1f else ZOOMED_IN
        if (!animationsEnabled) {
            zooming = false
            zoomStartNanos = null
            zoom = target
            return
        }
        zoomFrom = zoom
        zoomTo = target
        zoomStartNanos = null
        zooming = true
    }

    /** The front-facing pose at 1×, with nothing moving. */
    fun reset() {
        hold()
        zooming = false
        zoomStartNanos = null
        yaw = defaultYaw
        pitch = defaultPitch
        zoom = 1f
        lastStepNanos = null
    }

    /**
     * Advances the coast and the zoom to [nowNanos]. Returns whether the pose
     * changed, so the caller knows to redraw.
     */
    fun step(nowNanos: Long): Boolean {
        if (!isMoving) {
            lastStepNanos = null
            return false
        }
        val last = lastStepNanos
        val dt = if (last == null) FIRST_STEP_S
        else ((nowNanos - last) / NANOS_PER_S).coerceIn(0f, MAX_STEP_S)
        lastStepNanos = nowNanos

        if (isCoasting) coast(dt)
        if (zooming) advanceZoom(nowNanos)
        return true
    }

    private fun coast(dt: Float) {
        val decay = exp(-dt / COAST_TIME_CONSTANT_S)
        // The exact distance covered while slowing over dt, not v·dt.
        val travelled = COAST_TIME_CONSTANT_S * (1f - decay)
        yaw += yawVelocity * travelled
        val nextPitch = pitch + pitchVelocity * travelled
        pitch = nextPitch.coerceIn(-maxPitch, maxPitch)
        yawVelocity *= decay
        pitchVelocity = if (pitch != nextPitch) 0f else pitchVelocity * decay
        if (abs(yawVelocity) < STOP_RAD_PER_S) yawVelocity = 0f
        if (abs(pitchVelocity) < STOP_RAD_PER_S) pitchVelocity = 0f
    }

    private fun advanceZoom(nowNanos: Long) {
        val start = zoomStartNanos ?: (nowNanos - (FIRST_STEP_S * NANOS_PER_S).toLong())
            .also { zoomStartNanos = it }
        val t = ((nowNanos - start).toFloat() / ZOOM_DURATION_NANOS).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t)
        zoom = zoomFrom + (zoomTo - zoomFrom) * eased
        if (t >= 1f) {
            zoom = zoomTo
            zooming = false
            zoomStartNanos = null
        }
    }

    private fun atPitchLimit(velocity: Float): Boolean =
        (velocity > 0f && pitch >= maxPitch) || (velocity < 0f && pitch <= -maxPitch)

    companion object {
        /** How quickly a coast slows: it travels about `v·τ` before it stops. */
        const val COAST_TIME_CONSTANT_S = 0.25f
        /** Slower than this at release is a finger that stopped: no coast. */
        const val MIN_COAST_RAD_PER_S = 0.3f
        /** The fastest coast, so a hard flick turns it at most about 70°. */
        const val MAX_COAST_RAD_PER_S = 5f
        /** A coast this slow has stopped. */
        const val STOP_RAD_PER_S = 0.05f
        /** The double-tap's zoom. */
        const val ZOOMED_IN = 1.8f
        /** Above this a double-tap zooms out; at or below it, in. */
        const val ZOOMED_IN_THRESHOLD = 1.05f
        const val ZOOM_DURATION_NANOS = 320_000_000L
        const val FIRST_STEP_S = 1f / 60f
        const val MAX_STEP_S = 0.05f
        private const val NANOS_PER_S = 1_000_000_000f
    }
}
