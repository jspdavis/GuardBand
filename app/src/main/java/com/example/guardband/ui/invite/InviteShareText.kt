package com.example.guardband.ui.invite

import com.example.guardband.data.repository.InviteCode
import com.example.guardband.utils.HostedPages

/**
 * What the share sheet sends for a Circle invite: the `/join` link, which
 * opens the app where it is installed, and the code for typing in where it is
 * not. One wording for every screen that shares a code (onboarding, the
 * Safety tab). Kept in Kotlin, like every other `MSG_*`, so a ViewModel can
 * build it without a Context.
 *
 * The text holds a live credential: it goes to the share sheet only, never a log.
 */
object InviteShareText {

    /**
     * The last line (2026-12-11) is the reminder that reaches the guardian
     * first: without alert notifications on their phone they hear of nothing.
     */
    const val TEMPLATE =
        "Join my GuardBand Circle to see where I am if I need help: %1\$s\n" +
            "Or open GuardBand and enter the code %2\$s. It works for 24 hours.\n" +
            "When GuardBand asks, turn on alert notifications, so your phone tells you if I need help."

    /** [TEMPLATE] for [code], with the link built by [HostedPages]. */
    fun forCode(code: String): String = forCode(HostedPages.joinLink(code), code)

    /** Pure, for the tests: [link] given rather than built from `BuildConfig`. */
    fun forCode(link: String, code: String): String =
        String.format(TEMPLATE, link, InviteCode.display(code))
}
