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
    val nowMillis: Long = System.currentTimeMillis(),
    /** Which delete confirmation is open, if any ([DeleteStep]). */
    val deleteStep: DeleteStep = DeleteStep.NONE
) {
    val isInviteExpired: Boolean
        get() = circle?.let { it.inviteExpiresAt in 1..nowMillis } ?: false
}

/**
 * Deleting a Circle takes two confirmations (2026-12-07). Only a confirmed
 * [FINAL] deletes; Cancel or Back at either step goes back to [NONE] and
 * changes nothing.
 */
enum class DeleteStep {
    NONE,

    /** The first dialog: every member loses access to the band. */
    WARNING,

    /** The second, last dialog: names the Circle, says it cannot be undone. */
    FINAL
}
