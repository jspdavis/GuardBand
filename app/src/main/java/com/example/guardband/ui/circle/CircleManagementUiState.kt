package com.example.guardband.ui.circle

import com.example.guardband.data.model.Circle
import com.example.guardband.ui.track.CircleMemberUi

/**
 * UI state for [CircleManagementActivity].
 */
data class CircleManagementUiState(
    val isLoading: Boolean = true,
    val isMutating: Boolean = false,
    val circle: Circle? = null,
    val members: List<CircleMemberUi> = emptyList(),
    val isCurrentUserAdmin: Boolean = false,
    val errorMessage: String? = null,
    val nowMillis: Long = System.currentTimeMillis()
) {
    val isInviteExpired: Boolean
        get() = circle?.let { it.inviteExpiresAt in 1..nowMillis } ?: false
}
