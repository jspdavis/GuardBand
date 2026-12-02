package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert

/** One-shot events emitted by [TrackViewModel]. */
sealed interface TrackEvent {

    /**
     * Toast text. The wording stays in [TrackViewModel] as an `MSG_*`
     * constant, which it could not do if the Fragment had to supply its own
     * string for a bare event type.
     */
    data class ShowMessage(val text: String) : TrackEvent

    /**
     * Open [panic]'s Incident view: from a panic pin, or from "View incident"
     * on the band's bubble. The Fragment hands it to
     * [HomeViewModel.onOpenIncident][com.example.guardband.ui.home.HomeViewModel.onOpenIncident],
     * the one way every entry point opens an incident.
     */
    data class OpenIncident(val panic: Alert) : TrackEvent

    /** Focus the map camera on a specific Circle member's location. */
    data class FocusLocation(val location: Alert.Location) : TrackEvent

    /** Fit all Circle members with valid locations on the map. */
    object FitAllMembers : TrackEvent

    /** Circle created or joined successfully — close the input dialog. */
    data class CircleDialogSucceeded(val circleName: String) : TrackEvent

    /** Open the Circle Management screen for [circleId]. */
    data class OpenCircleManagement(val circleId: String) : TrackEvent
}
