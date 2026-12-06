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
    /**
     * The signed-in account owns the Circle (2026-12-07: "admin" means the
     * owner, and only the owner). It alone renames, removes members, sees
     * and shares the invite code, makes a new one and deletes the Circle;
     * everyone else sees the members and Leave. It cannot leave.
     */
    val isOwner: Boolean = false,
    val errorMessage: String? = null,
    val nowMillis: Long = System.currentTimeMillis()
) {
    val isInviteExpired: Boolean
        get() = circle?.let { it.inviteExpiresAt in 1..nowMillis } ?: false
}
