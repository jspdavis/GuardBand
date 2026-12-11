package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle

/**
 * Which promotions to primary guardian are new to this phone (Batch A,
 * 2026-12-11). Pure, so every rule is a JVM test; the Home host feeds it the
 * account's Circles as they change and keeps the result in
 * [PrimaryPromptStore].
 *
 * **Seen** is the set of Circles in which this phone has already seen the
 * account as primary. Each step:
 *
 * - **New** are the Circles it is primary in now and that are not seen:
 *   [Step.promoted], in the order given.
 * - **Seen becomes exactly the Circles it is primary in now.** A Circle where
 *   it stepped down, was made supporting again, left or was removed drops out,
 *   so a later promotion there is new again: at most one ask per promotion.
 * - **Marked whether or not anything is shown.** The caller offers alert
 *   notifications only when they are not on; a promotion seen while they are
 *   on is still marked, so turning them off months later never brings up a
 *   stale "made you a primary guardian".
 * - A Circle the account owns never counts: a wearer is never its own
 *   guardian.
 */
object PrimaryPromotions {

    data class Step(val promoted: List<Circle>, val seen: Set<String>)

    fun step(myUid: String?, circles: List<Circle>, seen: Set<String>): Step {
        if (myUid == null) return Step(emptyList(), seen)
        val primaryIn = circles
            .filter { it.ownerUid != myUid && myUid in it.primaryUids }
            .distinctBy { it.id }
        return Step(
            promoted = primaryIn.filter { it.id !in seen },
            seen = primaryIn.map { it.id }.toSet()
        )
    }
}
