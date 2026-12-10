package com.example.guardband.ui.home

/**
 * Where a notification asks the Home host to open: Alert history from an
 * alert, Alert notifications (over Settings) from the watch's ongoing
 * notification, and since Batch C1 the Incident view of a panic from its
 * alarm. Carried as an Intent extra by [HomeActivity.launchIntent]
 * and honoured only once the gate opens ([HomeViewModel.onLaunchTargetRequested]).
 */
enum class HomeLaunchTarget { ALERT_HISTORY, ALERT_NOTIFICATIONS, INCIDENT }
