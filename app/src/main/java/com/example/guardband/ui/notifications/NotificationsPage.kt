package com.example.guardband.ui.notifications

/**
 * Which page of the Notifications screen shows (2026-12-15): the [MENU]
 * of two rows, Inbox then Alerts, or one of the pages they open. Back on
 * [INBOX] or [ALERTS] returns to the [MENU]; Back on the menu leaves the
 * screen.
 */
enum class NotificationsPage {
    /** Two rows: Inbox, then Alerts. Where the bell always opens. */
    MENU,

    /** Messages from the GuardBand team. Nothing sends any yet. */
    INBOX,

    /** The band's alerts, with the filter chips (All, Panic, Check-in, Low battery). */
    ALERTS
}
