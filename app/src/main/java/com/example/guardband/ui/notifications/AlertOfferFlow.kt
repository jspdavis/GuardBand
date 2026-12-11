package com.example.guardband.ui.notifications

/** What [AlertOfferFlow] needs the screen to do. */
enum class AlertOfferEffect {
    /** Ask for `POST_NOTIFICATIONS`; the answer goes back to [AlertOfferFlow.onPermissionResult]. */
    REQUEST_PERMISSION,

    /** The switch is on and the phone allows it: start the alert watch (`AlertWatch.start`). */
    START_WATCH,

    /** Open this app's page in the phone's notification settings. */
    OPEN_SETTINGS
}

/**
 * The alert-notifications offer's rules (2026-12-11), shared by onboarding
 * and the Home host so there is one implementation: which dialog is up, what
 * its buttons do, and the step that waits for the answer. Plain Kotlin, no
 * Android type: each ViewModel owns one and turns [onOffer] into its state
 * and [effects] into its events, so the tests drive it directly.
 *
 * - [offer] shows a dialog and holds `then`, unless the watch is already on
 *   and allowed, when `then` runs at once.
 * - **Turn on** ([accept]) sets the switch at once, so it holds even when
 *   the permission comes later from the phone's settings, then starts the
 *   watch, asks for the permission, or (no prompt left) shows
 *   [AlertOffer.Blocked]. A dialog the screen drew as blocked from the start
 *   ([AlertPermission.BLOCKED]: its button read "Open settings") opens the
 *   settings instead.
 * - **Not now** ([dismissed]) changes nothing and goes on.
 * - [fix] is Turn on without a dialog, for a tap on a reminder.
 *
 * The permission request is marked ([AlertNotificationPrefs.permissionRequested])
 * when it is sent, for [AlertPermission]'s hard-block check. Main thread only.
 */
class AlertOfferFlow(
    private val prefs: AlertNotificationPrefs,
    private val notificationsAllowed: () -> Boolean,
    private val onOffer: (AlertOffer?) -> Unit,
    private val effects: (AlertOfferEffect) -> Unit
) {

    /** The dialog on screen, or null. */
    var current: AlertOffer? = null
        private set

    /** The step the offer holds back; null while none is out. */
    private var after: (() -> Unit)? = null

    /** Whether the watch is on and the phone allows it: nothing to offer. */
    fun isReady(): Boolean = prefs.watchEnabled && notificationsAllowed()

    fun offer(offer: AlertOffer, then: () -> Unit = {}) {
        if (isReady()) return then()
        after = then
        show(offer)
    }

    /**
     * The dialog's positive button. [canAskPermission]: the prompt can show
     * (API 33+, not granted, no hard block). [shownBlocked]: the screen drew
     * this offer as blocked, its button "Open settings".
     */
    fun accept(canAskPermission: Boolean, shownBlocked: Boolean = false) {
        val offer = current ?: return
        if (offer == AlertOffer.Blocked || shownBlocked) {
            prefs.watchEnabled = true
            effects(AlertOfferEffect.OPEN_SETTINGS)
            continueAfter()
            return
        }
        prefs.watchEnabled = true
        when {
            notificationsAllowed() -> {
                effects(AlertOfferEffect.START_WATCH)
                continueAfter()
            }
            canAskPermission -> {
                // The dialog goes; the step waits for the system prompt's answer.
                show(null)
                request()
            }
            else -> show(AlertOffer.Blocked)
        }
    }

    /**
     * The system prompt's answer. A grant starts the watch even when nothing
     * waits on it any more (the screen was recreated meanwhile); a refusal
     * leaves the switch on, for the phone's settings to complete.
     */
    fun onPermissionResult(granted: Boolean) {
        if (granted) effects(AlertOfferEffect.START_WATCH)
        if (after == null) return
        if (granted) continueAfter() else show(AlertOffer.Blocked)
    }

    /**
     * [offer]'s dialog went without its positive button: "Not now", Back, a
     * tap outside. Ignored unless [offer] is still the one on screen, since
     * a dialog the screen replaced is dismissed too.
     */
    fun dismissed(offer: AlertOffer) {
        if (current != offer) return
        continueAfter()
    }

    /**
     * Turn on with no dialog (a reminder's tap): the switch, then the watch,
     * the prompt, or the settings. Does nothing while a dialog is up.
     */
    fun fix(permission: AlertPermission) {
        if (current != null) return
        prefs.watchEnabled = true
        when (permission) {
            AlertPermission.ALLOWED -> effects(AlertOfferEffect.START_WATCH)
            AlertPermission.ASKABLE -> request()
            AlertPermission.BLOCKED -> effects(AlertOfferEffect.OPEN_SETTINGS)
        }
    }

    private fun request() {
        prefs.permissionRequested = true
        effects(AlertOfferEffect.REQUEST_PERMISSION)
    }

    private fun show(offer: AlertOffer?) {
        current = offer
        onOffer(offer)
    }

    private fun continueAfter() {
        val next = after
        after = null
        show(null)
        next?.invoke()
    }
}
