package com.example.guardband.ui.home

/**
 * Where a notification asks the Home host to open: Alert history from an
 * alert, Alert notifications (over Settings) from the watch's ongoing
 * notification, and since 2026-12-12 Track on the band of a guarded band's
 * panic ([TRACK_PANIC]: the alarm and the ordinary panic notification
 * alike; it replaced Batch C1's `INCIDENT`, the Incident view). Carried as
 * an Intent extra by [HomeActivity.launchIntent] and honoured only once the
 * gate opens ([HomeViewModel.onLaunchTargetRequested]).
 */
enum class HomeLaunchTarget { ALERT_HISTORY, ALERT_NOTIFICATIONS, TRACK_PANIC }
