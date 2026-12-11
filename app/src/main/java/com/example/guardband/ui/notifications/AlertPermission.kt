package com.example.guardband.ui.notifications

/**
 * Where this phone stands on GuardBand's notifications, for the
 * alert-notifications offer (2026-12-11): what "Turn on" can do from here.
 */
enum class AlertPermission {

    /** The phone lets the app post: Turn on only sets the switch and starts the watch. */
    ALLOWED,

    /** Not allowed, and the system prompt can still show (API 33+). */
    ASKABLE,

    /**
     * Not allowed, and no prompt will help: the phone's settings are the
     * only way, so the offer's button is "Open settings" from the start.
     */
    BLOCKED;

    companion object {

        /** The first API level with the runtime `POST_NOTIFICATIONS` prompt (Android 13). */
        const val PROMPT_API = 33

        /**
         * Pure, so every row is a JVM test; [AlertWatch.permissionState]
         * gathers the inputs.
         *
         * - [allowed]: the phone lets the app post right now.
         * - Below [PROMPT_API] there is no prompt: only the settings can allow it.
         * - [granted] yet not [allowed]: the permission is there but the app's
         *   notifications were switched off in the settings, where a prompt
         *   cannot reach.
         * - **A hard block** is [askedBefore] (this app launched the request
         *   once), not granted, and [rationale] false: Android shows the
         *   rationale flag after a first refusal and drops it once it will
         *   not ask again. Never asked reads the same flag as false, which is
         *   why the "asked before" mark is needed beside it.
         */
        fun of(
            allowed: Boolean,
            sdkInt: Int,
            granted: Boolean,
            askedBefore: Boolean,
            rationale: Boolean
        ): AlertPermission = when {
            allowed -> ALLOWED
            sdkInt < PROMPT_API -> BLOCKED
            granted -> BLOCKED
            askedBefore && !rationale -> BLOCKED
            else -> ASKABLE
        }
    }
}
