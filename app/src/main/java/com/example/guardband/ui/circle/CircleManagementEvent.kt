package com.example.guardband.ui.circle

/** One-shot events emitted by [CircleManagementViewModel]. */
sealed interface CircleManagementEvent {
    data class ShowMessage(val text: String) : CircleManagementEvent
    object Close : CircleManagementEvent
}
