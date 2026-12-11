package com.example.guardband.ui.track

/**
 * When the signal stub over the map shows (2026-12-12). It repeats what the
 * sheet under it already says, so a message from the band is shown for
 * [SHOW_MS] and then fades away; something new brings it back.
 *
 * What it is showing is a key ([keyOf]): the band, the message's
 * `sequenceId` and a panic's answer. The same key again (a re-render, the
 * 30 s ticker ageing "5 min ago") changes nothing; a new key (a newer
 * message, a panic acknowledged or resolved, another band) shows it again
 * for [SHOW_MS]. A null key is a stub that always shows: loading, a failed
 * read, and "Join Circle" with no band, which say something the sheet does
 * not. [reset] shows it again whatever the key, for a return to Track.
 *
 * Pure, with the clock passed in, so every rule is tested; the Fragment
 * owns the timer and the fade.
 */
class SignalStubTimer(private val showMs: Long = SHOW_MS) {

    /** Whether the stub is on screen, and for how much longer. */
    sealed interface Decision {
        /** Shown; hide it after [hideInMs]. Null: it never hides. */
        data class Show(val hideInMs: Long?) : Decision

        /** Its time is up. */
        object Hide : Decision
    }

    private var key: String? = null
    private var shownAt: Long = 0L
    private var started = false

    /** What the stub shows now, at [now], has this [key]. */
    fun decide(key: String?, now: Long): Decision {
        if (key == null) {
            // Always shown; the next message starts its own time.
            this.key = null
            started = false
            return Decision.Show(hideInMs = null)
        }
        if (!started || key != this.key) {
            this.key = key
            shownAt = now
            started = true
        }
        val left = showMs - (now - shownAt)
        return if (left > 0) Decision.Show(hideInMs = left) else Decision.Hide
    }

    /** Shows the stub again, for its full time, on the next [decide]. */
    fun reset() {
        started = false
    }

    companion object {
        /** How long a message stays on the stub. DESIGN: Jul */
        const val SHOW_MS = 12_000L

        /**
         * The stub's key, or null for a stub that always shows. [bandId] is
         * the band on screen; [answer] a panic's ([PanicAnswer]).
         */
        fun keyOf(signal: TrackSignal, bandId: String?, answer: PanicAnswer?): String? = when (signal) {
            is TrackSignal.Latest -> "$bandId|${signal.alert.sequenceId}|${answer?.name}"
            TrackSignal.None -> "$bandId|none"
            TrackSignal.Loading, TrackSignal.NoBand, TrackSignal.Unavailable -> null
        }
    }
}
