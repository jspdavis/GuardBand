package com.example.guardband.ui.mocksender

/**
 * The band's one physical button, decoded the way the firmware does it
 * (`firmware/guardband_band`, since 2026-12-17):
 *
 *  - **No panic running: hold [panicHoldMs] (1.5 s) → panic**, fired the
 *    moment the hold reaches it, without waiting for release: someone in
 *    trouble may not let go.
 *  - **No panic running: two taps within [doublePressMs] (2 s) → check-in**
 *    (FR-10), sent on the second tap.
 *  - **During a panic: two taps within [doublePressMs] → cancel**: tracking
 *    stops, the live page ends and one check-in is sent. A double tap during
 *    a panic is the cancel, not a check-in of its own. That check-in is also
 *    what stops the primary guardians' alarm (`PanicAlertDecider`).
 *  - **During a panic: a hold → nothing**: never a second panic.
 *  - **One tap alone → nothing**, so a bump sends nothing.
 *
 * A tap is a press let go before [panicHoldMs]; anything longer is a hold.
 * Whether a panic is running is asked when it matters (the hold reaching
 * its time, the second tap), not when the button went down, as the
 * firmware does.
 *
 * Pure and time-driven: every call takes the current time (a monotonic
 * clock, e.g. `SystemClock.elapsedRealtime`), and the caller schedules the
 * deadlines it is told about. So the rules are plain JVM tests
 * (`BandButtonDecoderTest`) and the Activity only wires timers to it.
 * Not for the main app: this is the debug harness standing in for the band.
 */
class BandButtonDecoder(
    val panicHoldMs: Long = PANIC_HOLD_MS,
    val doublePressMs: Long = DOUBLE_PRESS_MS
) {

    /** What a touch, a hold reaching its time, or a lapsed window amounts to. */
    enum class Gesture {
        /** Hold reached [panicHoldMs] with no panic running: send a panic, start tracking. */
        PANIC,

        /** Second tap within [doublePressMs] with no panic running: send a check-in. */
        CHECK_IN,

        /** Second tap within [doublePressMs] during a panic: stop tracking, end the page, send one check-in. */
        CANCEL_PANIC,

        /** A first tap: waiting up to [doublePressMs] for a second. */
        FIRST_PRESS,

        /** The first tap was not followed by a second in time: nothing is sent. */
        SINGLE_PRESS,

        /** Hold reached [panicHoldMs] during a panic: nothing is sent. */
        HOLD_DURING_PANIC
    }

    /** When the button went down, or null while it is up. */
    private var downAt: Long? = null

    /** Whether this hold has already fired (or been used up), so its release does nothing. */
    private var holdFired = false

    /** When the first tap of a possible double tap was let go. */
    private var firstPressAt: Long? = null

    /**
     * The button went down. Returns how long from now the hold fires: the
     * caller calls [holdReached] then, unless [up] came first.
     */
    fun down(now: Long): Long {
        downAt = now
        holdFired = false
        return panicHoldMs
    }

    /**
     * The hold's deadline came. [Gesture.PANIC] when no panic is running,
     * [Gesture.HOLD_DURING_PANIC] when one is, as long as the button is still
     * down and has been for long enough; null otherwise (a late timer after
     * the release, say). Either way the hold is used up: its release is not
     * a tap.
     */
    fun holdReached(now: Long, panicRunning: Boolean): Gesture? {
        val since = downAt ?: return null
        if (holdFired || now - since < panicHoldMs) return null
        holdFired = true
        firstPressAt = null
        return if (panicRunning) Gesture.HOLD_DURING_PANIC else Gesture.PANIC
    }

    /**
     * The button came up. On a second quick tap, [Gesture.CANCEL_PANIC] when a
     * panic is running then, else [Gesture.CHECK_IN]; [Gesture.FIRST_PRESS] on
     * a first (the caller then calls [windowLapsed] after [doublePressMs]);
     * null after a hold, which is never a tap.
     */
    fun up(now: Long, panicRunning: Boolean): Gesture? {
        val since = downAt ?: return null
        downAt = null
        if (holdFired) return null
        if (now - since >= panicHoldMs) {
            // A hold whose timer has not run yet: not a tap either.
            firstPressAt = null
            return null
        }
        val first = firstPressAt
        return if (first != null && now - first <= doublePressMs) {
            firstPressAt = null
            if (panicRunning) Gesture.CANCEL_PANIC else Gesture.CHECK_IN
        } else {
            firstPressAt = now
            Gesture.FIRST_PRESS
        }
    }

    /**
     * The double tap's deadline came. [Gesture.SINGLE_PRESS] when the first
     * tap is still waiting alone and its window is over; null otherwise (a
     * second tap already came, or the button is down again).
     */
    fun windowLapsed(now: Long): Gesture? {
        val first = firstPressAt ?: return null
        if (downAt != null || now - first < doublePressMs) return null
        firstPressAt = null
        return Gesture.SINGLE_PRESS
    }

    /** The touch was taken away (the system cancelled it): forget the press, send nothing. */
    fun cancel() {
        downAt = null
        holdFired = false
    }

    companion object {
        /** The band's panic hold, from the firmware: 1.5 s, firing while held. */
        const val PANIC_HOLD_MS = 1_500L

        /** FR-10 and SCHEMA.md: the second tap within 2 s (a check-in, or during a panic the cancel). */
        const val DOUBLE_PRESS_MS = 2_000L
    }
}
