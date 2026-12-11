package com.example.guardband.ui.notifications

import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.PanicRecords
import com.example.guardband.data.model.StatusRecord

/** Which guardians a panic rings for (Batch C1): the wearer's primary guardians. */
enum class GuardianTier { PRIMARY, SUPPORTING }

/** What one guardian's phone does about one panic, right now. */
enum class PanicAlertLevel {

    /** Rings: looping sound on the alarm stream, repeating vibration, the high-importance notification. */
    ALARM,

    /** The normal notification, and nobody is on it yet. (Escalation, C2, would start from here.) */
    PENDING,

    /** The normal notification: someone is on it, or this phone opened it, or it was resolved. */
    HANDLED,

    /** Past the 30-minute window: nothing rings and nothing waits. */
    ENDED
}

/**
 * Everything [PanicAlertDecider.decide] looks at for one panic on one phone.
 *
 * @param ownAck this account acknowledged it (stored, or tapped on this phone
 *   and not echoed back yet).
 * @param anyPrimaryAck a guardian who is primary **now** acknowledged it.
 * @param anyAck anyone acknowledged it.
 * @param opened this phone opened its Incident view.
 * @param resolvedByRightPerson it is RESOLVED, by the wearer or a guardian who
 *   is primary now ([PanicAlertDecider.resolvedByWearerOrPrimary]).
 * @param panicAgeMs how long ago the band sent it; negative when the band's
 *   clock runs ahead, which counts as just now.
 */
data class PanicAlertFacts(
    val tier: GuardianTier,
    val ownAck: Boolean = false,
    val anyPrimaryAck: Boolean = false,
    val anyAck: Boolean = false,
    val opened: Boolean = false,
    val resolvedByRightPerson: Boolean = false,
    val panicAgeMs: Long = 0L
)

/**
 * The panic alarm's rule (Batch C1, 2026-12-10). Pure, so the whole table is
 * a JVM test (`PanicAlertDeciderTest`); the service only applies it.
 *
 * - **A panic only, and a guarded band only.** The wearer's own band, and
 *   every check-in and low-battery alert, never reach here.
 * - **Past [WINDOW_MS] (30 minutes)** it is [PanicAlertLevel.ENDED], whatever
 *   else is true.
 * - **A primary guardian** rings ([PanicAlertLevel.ALARM]) until its own
 *   acknowledgement, a primary guardian's, opening the incident on this
 *   phone, or a Resolved set by the wearer or a current primary guardian.
 *   **A supporting guardian's acknowledgement does not stop it**: the parents
 *   keep being told until one of them is on it.
 * - **A supporting guardian** never rings: [PanicAlertLevel.PENDING] until
 *   anyone acknowledges, it opens the incident, or the right person resolves
 *   it, then [PanicAlertLevel.HANDLED].
 *
 * The service latches what it does with the answer: a panic that has left
 * ALARM on a phone never rings there again (an acknowledgement taken back by
 * a guardian who leaves must not restart anyone's alarm). The sound is also
 * capped at [SOUND_CAP_MS] of ringing ([soundAllowed]); the notification
 * stays.
 */
object PanicAlertDecider {

    /** FR-09's span: a panic older than this no longer rings or waits. */
    const val WINDOW_MS = 30 * 60 * 1000L

    /** The longest the looping sound plays on one phone for one panic. */
    const val SOUND_CAP_MS = 5 * 60 * 1000L

    fun decide(facts: PanicAlertFacts): PanicAlertLevel = with(facts) {
        if (panicAgeMs >= WINDOW_MS) return PanicAlertLevel.ENDED
        when (tier) {
            GuardianTier.PRIMARY ->
                if (ownAck || anyPrimaryAck || opened || resolvedByRightPerson) PanicAlertLevel.HANDLED
                else PanicAlertLevel.ALARM
            GuardianTier.SUPPORTING ->
                if (ownAck || anyAck || opened || resolvedByRightPerson) PanicAlertLevel.HANDLED
                else PanicAlertLevel.PENDING
        }
    }

    /**
     * Whether [status] is a Resolved that ends the alarm: written by the band's
     * owner (the wearer) or by a guardian in [primaryUids] **now**, not when it
     * was written. A status with no writer (an older build, or one written
     * before Batch C1) never does.
     */
    fun resolvedByWearerOrPrimary(status: StatusRecord?, ownerUid: String?, primaryUids: Collection<String>): Boolean {
        if (status?.status != AlertStatus.RESOLVED) return false
        val by = status.by ?: return false
        return by == ownerUid || by in primaryUids
    }

    /**
     * The facts for panic [sequenceId] on this phone, from what the service
     * holds. [ackedHere] is an Acknowledge tapped on this phone whose write
     * has not come back yet; it counts as this account's own.
     */
    fun factsFor(
        sequenceId: Long,
        records: PanicRecords,
        myUid: String?,
        ownerUid: String?,
        primaryUids: Collection<String>,
        opened: Boolean,
        ackedHere: Boolean,
        panicAgeMs: Long
    ): PanicAlertFacts {
        val acks = records.acksOf(sequenceId).keys
        val tier = if (myUid != null && myUid in primaryUids) GuardianTier.PRIMARY else GuardianTier.SUPPORTING
        val ownAck = ackedHere || (myUid != null && myUid in acks)
        return PanicAlertFacts(
            tier = tier,
            ownAck = ownAck,
            anyPrimaryAck = acks.any { it in primaryUids } || (ownAck && tier == GuardianTier.PRIMARY),
            anyAck = ownAck || acks.isNotEmpty(),
            opened = opened,
            resolvedByRightPerson = resolvedByWearerOrPrimary(records.statusOf(sequenceId), ownerUid, primaryUids),
            panicAgeMs = panicAgeMs
        )
    }

    /** Whether the looping sound may still play, [ringingSinceMs] after it started. */
    fun soundAllowed(ringingSinceMs: Long, nowMs: Long): Boolean = nowMs - ringingSinceMs < SOUND_CAP_MS
}
