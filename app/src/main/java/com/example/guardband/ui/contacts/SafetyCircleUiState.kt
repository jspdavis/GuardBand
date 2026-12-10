package com.example.guardband.ui.contacts

import com.example.guardband.data.model.Circle
import com.example.guardband.data.repository.CircleWritePlan
import com.example.guardband.ui.track.BandMarkerFace

/**
 * One guardian of the wearer's own Circle, on the Safety tab's "People who
 * watch over you" (2026-12-10).
 *
 * @param primaryEnabled the Primary switch may be turned on or off: always
 *   for a primary guardian, and for the others only while fewer than three
 *   are primary.
 */
data class WatcherRow(
    val uid: String,
    val name: String,
    val face: BandMarkerFace,
    val isPrimary: Boolean,
    val primaryEnabled: Boolean
)

/** The wearer's invite, as the Safety tab shows it. */
sealed interface InviteState {
    /** No code: "Create invite" (a code is made only on a tap). */
    object None : InviteState

    /** A live [code] (stored form) until [expiresAt]. */
    data class Live(val code: String, val expiresAt: Long) : InviteState

    /** The code is past its 24 hours: Regenerate or Revoke. */
    data class Expired(val code: String) : InviteState
}

/**
 * A Circle the account guards, on "People you look out for" (2026-12-10):
 * [wearerLabel] is the wearer's first name ("Ana C." on a clash, as on
 * Track), "" when the record has none; [isPrimary] says the wearer made this
 * account one of its primary guardians, which it may drop.
 */
data class GuardedRow(val circleId: String, val wearerLabel: String, val isPrimary: Boolean)

/** A guardian who shared a number with the wearer: a candidate for "Add from your Circle". */
data class CircleCandidate(val uid: String, val name: String, val phone: String)

/**
 * Render state for the Circle half of the Safety tab ([SafetyCircleViewModel]).
 *
 * @param ownCircle the Circle of the band the account wears, or null (no
 *   band, or its Circle has not been made yet).
 * @param guarded the Circles the account is a guardian in (B6: "People you
 *   look out for").
 */
data class SafetyCircleUiState(
    val isLoading: Boolean = true,
    val ownCircle: Circle? = null,
    val watchers: List<WatcherRow> = emptyList(),
    val guarded: List<Circle> = emptyList(),
    /** [guarded] as rows, in the same order. */
    val guardedRows: List<GuardedRow> = emptyList(),
    val isMutating: Boolean = false,
    val nowMillis: Long = 0L,
    /** The members of the own Circle could not be read; the list keeps what it had. */
    val membersFailed: Boolean = false
) {
    val primaryCount: Int get() = watchers.count { it.isPrimary }

    /** Three primary guardians: the others' switches are off, and a line says why. */
    val primaryFull: Boolean get() = primaryCount >= CircleWritePlan.PRIMARY_SLOTS.size

    val showWatchers: Boolean get() = ownCircle != null

    /**
     * "People you look out for": only when the account guards at least one
     * Circle (for a wearer, one that is not its own; decision 8).
     */
    val showGuarding: Boolean get() = guardedRows.isNotEmpty()

    val invite: InviteState
        get() {
            val circle = ownCircle ?: return InviteState.None
            if (circle.inviteCode.isBlank()) return InviteState.None
            return if (circle.inviteExpiresAt in 1..nowMillis) InviteState.Expired(circle.inviteCode)
            else InviteState.Live(circle.inviteCode, circle.inviteExpiresAt)
        }
}

/** One-shot events from [SafetyCircleViewModel]. */
sealed interface SafetyCircleEvent {
    data class ShowMessage(val text: String) : SafetyCircleEvent

    /** The share sheet with [text]: the `/join` link and the code. */
    data class ShareInvite(val text: String) : SafetyCircleEvent

    /** Copy [code] to the clipboard, as shown (`XXXX-XXXX`). */
    data class CopyInvite(val code: String) : SafetyCircleEvent

    /** Ask which of [candidates] to add; the pick goes to the contact editor. */
    data class PickFromCircle(val candidates: List<CircleCandidate>) : SafetyCircleEvent
}
