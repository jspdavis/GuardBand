package com.example.guardband.ui.notifications

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import com.example.guardband.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Draws [AlertOffer]s (2026-12-11) for any screen that holds an
 * [AlertOfferFlow]: onboarding and the Home host. A MaterialAlertDialog with
 * no layout of its own.
 *
 * - Turn on (or Open settings) and Not now. **When the phone blocks the app
 *   and no prompt can help** ([AlertPermission.BLOCKED]: Android 12 and
 *   below, the app's notifications switched off, or a hard block), the offer
 *   says so and its button is Open settings from the start.
 * - [render] is called with every state; a changed offer replaces the
 *   dialog, and the old one's dismissal still names its own offer, which the
 *   flow then ignores.
 * - [release] in `onDestroy`: the dialog goes without counting as Not now,
 *   so a recreated screen shows it again from state.
 *
 * @param askedBefore the "asked before" mark, read when the dialog is drawn.
 */
class AlertOfferDialog(
    private val activity: Activity,
    private val askedBefore: () -> Boolean,
    private val onAccepted: (canAskPermission: Boolean, shownBlocked: Boolean) -> Unit,
    private val onDismissed: (AlertOffer) -> Unit
) {
    private var dialog: AlertDialog? = null
    private var shown: AlertOffer? = null

    fun render(offer: AlertOffer?) {
        if (offer == shown) return
        dialog?.dismiss()
        dialog = null
        shown = offer
        if (offer == null) return

        val blocked = offer != AlertOffer.Blocked && permission() == AlertPermission.BLOCKED
        val title = when (offer) {
            is AlertOffer.Primary -> R.string.dialog_alert_offer_primary_title
            AlertOffer.Blocked -> R.string.dialog_alert_offer_blocked_title
            else -> R.string.dialog_alert_offer_title
        }
        val base = when (offer) {
            is AlertOffer.Guardian -> activity.getString(
                R.string.dialog_alert_offer_guardian_message,
                offer.wearerName.ifEmpty { activity.getString(R.string.label_alert_offer_wearer_fallback) }
            )
            AlertOffer.Wearer -> activity.getString(R.string.dialog_alert_offer_wearer_message)
            is AlertOffer.Primary -> activity.getString(
                R.string.dialog_alert_offer_primary_message,
                offer.wearerName.ifEmpty { activity.getString(R.string.label_alert_offer_primary_fallback) }
            )
            AlertOffer.Blocked -> activity.getString(R.string.label_settings_alert_notifications_blocked)
        }
        val message = if (blocked) {
            base + "\n\n" + activity.getString(R.string.label_settings_alert_notifications_blocked)
        } else {
            base
        }
        val positive = if (blocked || offer == AlertOffer.Blocked) R.string.btn_alert_offer_open_settings
        else R.string.btn_alert_offer_turn_on

        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.btn_onboarding_not_now, null)
            .setPositiveButton(positive) { _, _ ->
                // Read again at the tap: the settings may have changed meanwhile.
                onAccepted(permission() == AlertPermission.ASKABLE, blocked)
            }
            .setOnDismissListener {
                if (shown == offer) {
                    dialog = null
                    shown = null
                }
                onDismissed(offer)
            }
            .show()
    }

    fun release() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
        shown = null
    }

    private fun permission(): AlertPermission = AlertWatch.permissionState(activity, askedBefore())
}
