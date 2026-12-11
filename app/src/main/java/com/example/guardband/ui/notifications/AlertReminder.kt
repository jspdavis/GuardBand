package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import com.example.guardband.utils.PersonNames

/**
 * Track's alert-notifications reminder (Batch B, 2026-12-11): a quiet card,
 * never a dialog, for a **primary guardian** whose alert notifications are
 * off or blocked. A supporting guardian never sees it (decision B1: they get
 * ordinary notifications, not an alarm). It has no dismiss button and goes
 * only when the problem is fixed, so the promotion dialog is never repeated.
 *
 * @property wearerName the one wearer's first name; empty when the account is
 *   primary for several wearers or the name is unknown, which reads "someone
 *   you look out for".
 * @property blocked a tap opens the phone's settings ([AlertPermission.BLOCKED])
 *   rather than turning alerts on in the app.
 */
data class AlertReminder(val wearerName: String, val blocked: Boolean) {

    companion object {

        /**
         * The reminder to show, or null. Pure, so every rule is a JVM test.
         *
         * - Shown while the account is primary in at least one Circle it does
         *   not own, **and** the switch is off or the phone does not allow
         *   notifications ([switchOn], [allowed]).
         * - [permission] is the phone's last known answer
         *   ([AlertPermission.of]); null (not checked yet) reads as askable.
         */
        fun of(
            myUid: String?,
            circles: List<Circle>,
            switchOn: Boolean,
            allowed: Boolean,
            permission: AlertPermission?
        ): AlertReminder? {
            if (myUid == null) return null
            if (switchOn && allowed) return null
            val wearers = circles
                .filter { it.ownerUid != myUid && myUid in it.primaryUids }
                .distinctBy { it.ownerUid }
            if (wearers.isEmpty()) return null
            val name = if (wearers.size == 1) PersonNames.firstName(wearers[0].ownerName) else ""
            return AlertReminder(
                wearerName = name,
                blocked = !allowed && permission == AlertPermission.BLOCKED
            )
        }
    }
}
