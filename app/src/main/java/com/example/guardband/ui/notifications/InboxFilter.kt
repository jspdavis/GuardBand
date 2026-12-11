package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType

/**
 * The inbox's filter chips (2026-12-11): All, or one alert type. UI state
 * only: it narrows what is already loaded and reads nothing new. An alert of
 * a type the app does not know ("Unknown alert") shows under [ALL] only.
 */
enum class InboxFilter(private val type: AlertType?) {
    ALL(null),
    PANIC(AlertType.PANIC),
    CHECKIN(AlertType.CHECKIN),
    LOW_BATTERY(AlertType.LOW_BATTERY);

    fun matches(alert: Alert): Boolean = type == null || alert.alertType() == type
}
