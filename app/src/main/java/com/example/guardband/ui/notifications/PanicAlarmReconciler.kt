package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Alert

/** Where one panic stands on this phone. */
enum class PanicPhase {
    /** Tracked, nothing posted yet. */
    NEW,

    /** The normal notification; it has never rung here, so it may still start (made primary meanwhile). */
    NORMAL,

    /** Ringing: insistent alarm notification, looping sound. */
    RINGING,

    /** Still the alarm notification, but the sound and vibration have stopped at the 5-minute cap. */
    RINGING_CAPPED
}

/** One panic the service posted this run, and what it has shown for it. */
data class TrackedPanic(
    val alert: Alert,
    val firstSeenMs: Long,
    val phase: PanicPhase = PanicPhase.NEW,
    val ringingSinceMs: Long? = null
)

/** What to do to a panic's notification. */
sealed class PanicAlarmAction {
    abstract val alert: Alert

    /** The normal panic notification, as before Batch C1. */
    data class PostNormal(override val alert: Alert) : PanicAlarmAction()

    /** The alarm notification; [insistent] repeats its vibration (false once capped). */
    data class PostAlarm(override val alert: Alert, val insistent: Boolean) : PanicAlarmAction()

    /** The alarm is over: the notification again, silent, not ongoing. */
    data class PostCalm(override val alert: Alert) : PanicAlarmAction()
}

/** The new state, what to post, and whether any panic of this band should be sounding. */
data class PanicAlarmStep(
    val tracked: Map<Long, TrackedPanic>,
    val actions: List<PanicAlarmAction>,
    val sounding: Boolean
)

/**
 * Applies [PanicAlertDecider]'s levels to the panics one band's watch is
 * tracking (Batch C1). Pure, so the latch and the cap are JVM tests.
 *
 * - **First sight:** ALARM rings; anything else gets the normal notification.
 * - **The latch:** a panic that stops ringing (HANDLED, PENDING or ENDED) gets
 *   the calm notification and is dropped, so it can never ring again here,
 *   even if an acknowledgement disappears (a guardian who acknowledged and
 *   then left).
 * - **The cap:** ringing past [PanicAlertDecider.SOUND_CAP_MS] re-posts the
 *   alarm without its repeating vibration and stops the sound; the
 *   notification stays until something stops the alarm.
 * - A panic that never rang may start (its guardian was made primary while it
 *   was live); one that ENDED without ringing is dropped quietly.
 */
object PanicAlarmReconciler {

    fun step(tracked: Map<Long, TrackedPanic>, levels: Map<Long, PanicAlertLevel>, nowMs: Long): PanicAlarmStep {
        val next = mutableMapOf<Long, TrackedPanic>()
        val actions = mutableListOf<PanicAlarmAction>()
        for ((seq, panic) in tracked) {
            val level = levels[seq] ?: PanicAlertLevel.PENDING
            when (panic.phase) {
                PanicPhase.NEW, PanicPhase.NORMAL -> when {
                    level == PanicAlertLevel.ALARM -> {
                        actions += PanicAlarmAction.PostAlarm(panic.alert, insistent = true)
                        next[seq] = panic.copy(phase = PanicPhase.RINGING, ringingSinceMs = nowMs)
                    }
                    panic.phase == PanicPhase.NEW -> {
                        actions += PanicAlarmAction.PostNormal(panic.alert)
                        if (level != PanicAlertLevel.ENDED) next[seq] = panic.copy(phase = PanicPhase.NORMAL)
                    }
                    level != PanicAlertLevel.ENDED -> next[seq] = panic
                    // NORMAL and ENDED: dropped, its notification stays as it is.
                }
                PanicPhase.RINGING, PanicPhase.RINGING_CAPPED -> when {
                    level != PanicAlertLevel.ALARM -> actions += PanicAlarmAction.PostCalm(panic.alert)
                    panic.phase == PanicPhase.RINGING &&
                        !PanicAlertDecider.soundAllowed(panic.ringingSinceMs ?: nowMs, nowMs) -> {
                        actions += PanicAlarmAction.PostAlarm(panic.alert, insistent = false)
                        next[seq] = panic.copy(phase = PanicPhase.RINGING_CAPPED)
                    }
                    else -> next[seq] = panic
                }
            }
        }
        return PanicAlarmStep(next, actions, sounding = next.values.any { it.phase == PanicPhase.RINGING })
    }
}
