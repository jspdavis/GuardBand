package com.example.guardband.data.repository

/**
 * The server's time as this phone best knows it: the phone's clock corrected
 * by the offset Firebase measures when it connects (`.info/serverTimeOffset`,
 * read by [FirebaseCircleRepository]).
 *
 * An invite's `expiresAt` is written by the phone, and the rules refuse one
 * more than 25 hours past the **server's** now. With the raw phone clock, a
 * phone more than an hour fast could not make an invite at all, and a slow one
 * showed the wrong expiry. Corrected by the offset, the phone's own clock no
 * longer matters.
 *
 * Pure, so it is unit-testable; the read itself is the repository's.
 */
object ServerTime {

    /**
     * [deviceNowMillis] plus [offset] (milliseconds, as RTDB delivers it: a
     * Long, or a Double), or null when [offset] is missing or not a finite
     * number. Null is the caller's cue to say "check your phone's date and
     * time" rather than guess.
     */
    fun estimate(deviceNowMillis: Long, offset: Any?): Long? = when (offset) {
        is Long -> deviceNowMillis + offset
        is Int -> deviceNowMillis + offset
        is Double -> if (offset.isFinite()) deviceNowMillis + offset.toLong() else null
        is Float -> if (offset.isFinite()) deviceNowMillis + offset.toLong() else null
        else -> null
    }
}
