package com.example.guardband.ui.contacts

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.Circle
import com.example.guardband.data.repository.CircleWritePlan
import com.example.guardband.ui.device.BandPosition
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.BandReport
import com.example.guardband.ui.track.Elapsed

/**
 * One member of the wearer's own Circle, on the Safety tab's Circles
 * section (2026-12-10): a guardian, or the wearer itself ([isWearer], the
 * "You" row the Stitch mockup puts first, 2026-12-12).
 *
 * @param primaryEnabled the guardian may be made primary or stop being one:
 *   always for a primary guardian, and for the others only while fewer than
 *   three are primary. Never for the wearer's own row.
 */
data class WatcherRow(
    val uid: String,
    val name: String,
    val face: BandMarkerFace,
    val isPrimary: Boolean,
    val primaryEnabled: Boolean,
    val isWearer: Boolean = false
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
 * A Circle the account guards, on the Watching section (2026-12-10):
 * [wearerLabel] is the wearer's first name ("Ana C." on a clash, as on
 * Track), "" when the record has none; [isPrimary] says the wearer made this
 * account one of its primary guardians, which it may drop.
 */
data class GuardedRow(
    val circleId: String,
    val wearerLabel: String,
    val isPrimary: Boolean,
    /**
     * The wearer's face for the card: its photo once the Circle's members
     * have been read (2026-12-12), its initials from the Circle record until
     * then.
     */
    val face: BandMarkerFace? = null,
    /** The Circle's band, for View Map (Track on that band). */
    val bandId: String? = null,
    /**
     * What the band last reported, for the card's strip and dot; null until
     * the band has been read (it is read only while Watching shows) or after
     * access to it ended.
     */
    val band: GuardedBand? = null
)

/**
 * A guarded band on its Watching card (Stitch safety_watching, 2026-12-12),
 * from `devices/{band}/latest` through [BandReport], the one place those
 * rules live.
 *
 * [isReporting] is the dot: "Reporting", never "Online" (CLAUDE.md, "Track
 * and map"). An idle band sends nothing, so it is false most of the time.
 * [position] follows [BandPosition.of]: an alert's position by a name looked
 * up for it, a tracking position as "On the move", never coordinates.
 */
data class GuardedBand(
    val hasReported: Boolean,
    val isReporting: Boolean,
    val elapsed: Elapsed?,
    val battery: Alert.Battery?,
    val isBatteryLow: Boolean,
    val position: BandPosition
) {
    companion object {
        fun of(report: BandReport, nowMillis: Long, placeNames: Map<String, String>) = GuardedBand(
            hasReported = report.hasReported,
            isReporting = report.isReporting(nowMillis),
            elapsed = report.elapsed(nowMillis),
            battery = report.battery,
            isBatteryLow = report.isBatteryLow,
            position = BandPosition.of(report.location, report.locationFromTracking, placeNames)
        )
    }
}

/**
 * A guardian who shared a number with the wearer: a candidate for "Add from
 * your Circle". [face] is the member row's photo or initials, for the picker.
 */
data class CircleCandidate(
    val uid: String,
    val name: String,
    val phone: String,
    val face: BandMarkerFace = BandMarkerFace(photoUrl = null, initials = "")
)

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
    /** The wearer's own row ("You"), first in the Circles list; null until the members are read. */
    val wearer: WatcherRow? = null,
    val guarded: List<Circle> = emptyList(),
    /** [guarded] as rows, in the same order. */
    val guardedRows: List<GuardedRow> = emptyList(),
    val isMutating: Boolean = false,
    val nowMillis: Long = 0L,
    /** The members of the own Circle could not be read; the list keeps what it had. */
    val membersFailed: Boolean = false
) {
    /** The Circles list as shown: the wearer's own row, then [watchers]. */
    val memberRows: List<WatcherRow> get() = listOfNotNull(wearer) + watchers

    val primaryCount: Int get() = watchers.count { it.isPrimary }

    /** Three primary guardians: the others' Make primary is off, and a line says why. */
    val primaryFull: Boolean get() = primaryCount >= CircleWritePlan.PRIMARY_SLOTS.size

    val showWatchers: Boolean get() = ownCircle != null

    /**
     * The Watching section's list: only when the account guards at least one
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

    /** Ask which of [candidates] to add (the picker dialog, several at once). */
    data class PickFromCircle(val candidates: List<CircleCandidate>) : SafetyCircleEvent
}
