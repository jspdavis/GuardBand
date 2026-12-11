package com.example.guardband.ui.track

import com.example.guardband.data.model.AlertStatus

/**
 * How the band's face pin is drawn (2026-12-11, `feature/track-always-pin`).
 * The face is always on the map once the band has sent a message with
 * coordinates ([TrackUiState.located]); this says what it looks like.
 * [TrackUiState.pinStyle] decides, in this order.
 */
enum class PinStyle {
    /**
     * The band's latest non-tracking alert is a panic **nobody has
     * acknowledged**: the red ring, however old it is. Never faded: a quiet
     * band must not make an unanswered panic look like an old check-in.
     */
    PANIC,

    /**
     * The panic has been acknowledged but not resolved, and is under
     * [TrackViewModel.ACKNOWLEDGED_CAP_MS] (24 h) old (2026-12-11): the
     * full-colour face, never faded, in an amber ring (`alert_low_battery`,
     * the Acknowledged chip's colour in the rows and the Incident view) with a
     * 1 dp darker outline and a check badge, and "Acknowledged · Last seen
     * 2 hr ago" under it. "Someone is on it", not "old data"; the badge and
     * the word carry it, never the colour alone.
     */
    ACKNOWLEDGED,

    /**
     * The newest located message is [TrackViewModel.ACTIVE_WINDOW_MS] old or
     * more (or its time cannot be read): the face in grey, faded, in a dashed
     * ring, with "Last seen 2 hr ago" under it. The label and the dashed ring
     * carry the meaning too, so it never rests on grey alone.
     */
    STALE,

    /** Recent enough: the full-colour face in its white ring. */
    LIVE
}

/** Where a panic stands, for the face pin and the signal stub (2026-12-11). */
enum class PanicAnswer {
    /** Nobody has acknowledged it: [PinStyle.PANIC], red. */
    UNANSWERED,

    /** A guardian is on it, not resolved: [PinStyle.ACKNOWLEDGED], amber, within the cap. */
    ACKNOWLEDGED,

    /** Its status is Resolved: the face follows the normal live and stale rules. */
    RESOLVED
}

/**
 * **When a panic counts as answered** (decided 2026-12-11): any guardian has
 * acknowledged it (`incidentAcks/{band}/{seq}`, which only guardians may
 * write), or its status is Acknowledged or Resolved
 * (`incidentStatus/{band}/{seq}`). Until then [PinStyle.PANIC] holds.
 * Resolved wins over any acknowledgement ([answerOf]). Track only: the alarm
 * and the notifications decide for themselves.
 */
object PanicAcknowledgement {

    fun answerOf(
        sequenceId: Long,
        acks: Map<Long, Map<String, Long>>,
        statuses: Map<Long, AlertStatus>
    ): PanicAnswer = when {
        statuses[sequenceId] == AlertStatus.RESOLVED -> PanicAnswer.RESOLVED
        acks[sequenceId].orEmpty().isNotEmpty() ||
            statuses[sequenceId] == AlertStatus.ACKNOWLEDGED -> PanicAnswer.ACKNOWLEDGED
        else -> PanicAnswer.UNANSWERED
    }

    /** Acknowledged or resolved: anything but [PanicAnswer.UNANSWERED]. */
    fun isAcknowledged(
        sequenceId: Long,
        acks: Map<Long, Map<String, Long>>,
        statuses: Map<Long, AlertStatus>
    ): Boolean = answerOf(sequenceId, acks, statuses) != PanicAnswer.UNANSWERED
}
