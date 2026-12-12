package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.CircleRole

/**
 * Render model for one member inside an active Circle on the Track screen.
 *
 * Combines the member's account profile ([displayName]: the name others
 * see, their display name or else their first name; [face]), their
 * paired band ([deviceId]), and their latest live/retained band report
 * ([location], [battery], [isOnline], [elapsed]).
 */
data class CircleMemberUi(
    val uid: String,
    val displayName: String,
    val photoUrl: String?,
    val role: CircleRole,
    val deviceId: String?,
    val isCurrentUser: Boolean,
    val face: BandMarkerFace,
    /** One of the Circle's primary guardians (up to three): a shield on the strip. */
    val isPrimary: Boolean = false,
    val isLoading: Boolean = false,
    val hasError: Boolean = false,
    val hasReported: Boolean = false,
    val location: Alert.Location? = null,
    val battery: Alert.Battery? = null,
    val isOnline: Boolean = false,
    val elapsed: Elapsed? = null,
    val locationFromTracking: Boolean = false,
    val latestAlert: Alert? = null,
    val placeName: String? = null
) {
    val hasFix: Boolean get() = location != null && AlertPinSelector.isUsable(location)

    val isPanic: Boolean get() = latestAlert?.alertType() == AlertType.PANIC

    val status: WearerLiveStatus
        get() = when {
            isPanic -> WearerLiveStatus.PANIC
            isOnline -> WearerLiveStatus.SAFE
            else -> WearerLiveStatus.OFFLINE
        }
}
