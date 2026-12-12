package com.example.guardband.ui.home

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.ui.notifications.PanicKey
import com.example.guardband.ui.track.BandStatus
import com.example.guardband.ui.track.PanicAnswer

/**
 * When a guarded band's panic takes the Home host to Track (panic
 * auto-navigation, 2026-12-12). Pure, so every rule is a plain JVM test;
 * [HomeViewModel] feeds it each band's newest panic
 * ([com.example.guardband.data.repository.AlertRepository.observeLatestPanic])
 * and does what it says.
 *
 * - **The first read after a listener starts** jumps only for a panic under
 *   [FRESH_ON_OPEN_MS] old: opening the app during a live panic goes to it,
 *   an old panic never moves the screen.
 * - **A newer panic** (a higher `sequenceId` than the listener has seen) is
 *   a candidate unless it is over [STALE_AFTER_MS] old (the alarm's own end).
 * - **Once per panic:** a panic this phone already handled (jumped to,
 *   opened, or tapped in a notification) never jumps again.
 * - **Answered panics never jump** ([shouldJump]).
 * - A later panic on another band simply wins (no queue): known limitation.
 *
 * A timestamp in the future counts as fresh (the band's clock can run
 * ahead); an unreadable one counts as fresh for a live arrival, which has
 * just come in, and as stale on the first read, which cannot tell.
 */
object PanicAutoNav {

    /** The first read's window: a panic younger than this is a live one. */
    const val FRESH_ON_OPEN_MS = 5 * 60_000L

    /** A newly read panic older than this is not followed (the alarm's own 30 minutes). */
    const val STALE_AFTER_MS = 30 * 60_000L

    /**
     * What one read of a band's newest panic means.
     *
     * @param baseline the highest panic `sequenceId` the listener has now seen.
     * @param candidate the panic to jump to once [shouldJump] agrees; null for none.
     * @param onOpen whether [candidate] comes from the listener's first read.
     */
    data class Decision(
        val baseline: Long?,
        val candidate: PanicKey? = null,
        val onOpen: Boolean = false
    )

    /**
     * @param newest the band's newest panic, or null when it has none.
     * @param firstRead true for the listener's first successful read.
     * @param baseline the highest panic `sequenceId` seen so far; null for none.
     * @param handled whether this phone already handled [newest].
     */
    fun decide(
        bandId: String,
        newest: Alert?,
        firstRead: Boolean,
        baseline: Long?,
        handled: Boolean,
        nowMs: Long
    ): Decision {
        if (newest == null || newest.alertType() != AlertType.PANIC) return Decision(baseline)
        val seq = newest.sequenceId
        // The query holds the newest panic only, so its number is the
        // baseline. A lower one than before is a band whose history
        // restarted (a new identity): read by its age alone, like a first read.
        if (handled) return Decision(seq)

        val sentMs = BandStatus.parseIsoUtcMillis(newest.timestamp)
        val age = sentMs?.let { nowMs - it }
        val key = PanicKey(bandId, seq)
        val freshOnOpen = age != null && age <= FRESH_ON_OPEN_MS
        return when {
            firstRead || (baseline != null && seq < baseline) ->
                if (freshOnOpen) Decision(seq, key, onOpen = true) else Decision(seq)
            baseline == null || seq > baseline ->
                if (age != null && age > STALE_AFTER_MS) Decision(seq) else Decision(seq, key)
            else -> Decision(seq)
        }
    }

    /**
     * After the candidate's answer was read: an unanswered panic jumps, an
     * acknowledged or resolved one never does. When the answer could not be
     * read ([answer] null), a live arrival still jumps (a panic comes first)
     * and a first-read one does not (it may be long answered).
     */
    fun shouldJump(answer: PanicAnswer?, onOpen: Boolean): Boolean = when (answer) {
        PanicAnswer.UNANSWERED -> true
        PanicAnswer.ACKNOWLEDGED, PanicAnswer.RESOLVED -> false
        null -> !onOpen
    }
}
