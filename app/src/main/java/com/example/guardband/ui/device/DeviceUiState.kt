package com.example.guardband.ui.device

import com.example.guardband.data.model.Alert
import com.example.guardband.ui.alert.AlertPlaces
import com.example.guardband.ui.track.BandMarkerFace
import com.example.guardband.ui.track.Elapsed
import com.example.guardband.utils.PersonNames

/**
 * Render state for [DeviceFragment]: the account header, the band (through
 * [pairing]), the account connected to it, its display name and its phone
 * number.
 */
data class DeviceUiState(
    /** Avatar, display name and email at the top. */
    val header: DeviceHeader,

    /**
     * The account's **own** band (the one it wears), and what it says.
     * Bands it only watches are not shown here. **[DevicePairing.Paired] in
     * practice today**, with the one hard-coded band every account wears.
     */
    val pairing: DevicePairing,

    /** How the account signs in, and whether its email is verified. */
    val account: ConnectedAccount,

    /**
     * The display name the account chose (2026-12-12), or null while it has
     * chosen none and its first name shows. From the profile read; a save
     * puts what was stored here.
     */
    val displayName: String? = null,

    /** A change to [displayName] is in flight: the row is off. */
    val isSavingDisplayName: Boolean = false,

    /**
     * The account's own number (2026-12-10), stored form, or null when it has
     * none. From the Safety tab's ViewModel, which already listens to it.
     */
    val ownPhone: String? = null,

    /** A change to [ownPhone] is in flight: the row is off. */
    val isSavingPhone: Boolean = false
) {
    /** The first name the display name defaults to, from the header's name. */
    val firstName: String get() = PersonNames.firstName(header.name)

    /** What others see: the chosen display name, else the first name. */
    val shownDisplayName: String get() = PersonNames.shown(displayName, header.name)
}

/** One-shot events from [DeviceViewModel]: the phone row's (2026-12-10) and the display name row's (2026-12-12). */
sealed interface DeviceEvent {
    /** Open the display name's editor on [current], what others see now. */
    data class ShowDisplayNameEditor(val current: String) : DeviceEvent

    /** Open the number's editor on [phone] (null: empty, and no Remove). */
    data class ShowPhoneEditor(val phone: String?) : DeviceEvent

    data class ShowMessage(val text: String) : DeviceEvent
}

/**
 * The header: [face] is the same photo-or-initials the band's marker uses
 * ([BandMarkerFace.of]), so the two can never disagree about whose picture
 * it is. [name] already falls back to "User".
 */
data class DeviceHeader(
    val name: String,
    val email: String,
    val face: BandMarkerFace
)

/**
 * Whether the account wears a band, from [BandRepository][com.example.guardband.data.repository.BandRepository]
 * through [BandSelection.ownBandOf][com.example.guardband.data.repository.BandSelection.ownBandOf].
 */
sealed interface DevicePairing {

    /**
     * The account's bands have not been read yet. Never seen today: the
     * fixed band answers before the first frame.
     */
    object Loading : DevicePairing

    /**
     * The account wears no band (it may still watch friends'). Unreachable
     * until pairing exists.
     */
    object Unpaired : DevicePairing

    /**
     * A band is linked: [bandId] is the id it reports under, [band] what it
     * has said.
     */
    data class Paired(val bandId: String, val band: BandCard) : DevicePairing
}

/**
 * The band card. Distinguished by which fields are set, like Track's state,
 * so the card keeps what it showed while a later read fails.
 */
data class BandCard(
    /** True until the history window's first read completes. */
    val isLoading: Boolean = true,

    /** The read failed with nothing to show; the card says so instead. */
    val errorMessage: String? = null,

    /** The band has reported at all. False is the "No data from the band yet" state. */
    val hasReported: Boolean = false,

    /** Reported within the last 180 s ([com.example.guardband.ui.track.BandStatus.ONLINE_THRESHOLD_MS]). */
    val isReporting: Boolean = false,

    /** How long ago it last reported, for "Last seen 5 min ago"; null when unreadable. */
    val lastSeen: Elapsed? = null,

    /** Last known battery, retained across reports without one. */
    val battery: Alert.Battery? = null,

    /** At or below FR-11's 20%: the battery shows orange. */
    val isBatteryLow: Boolean = false,

    /** The newest panic, check-in, low-battery or unknown alert (D2's latest), if any. */
    val lastAlert: LastAlert? = null,

    /** The band's last known position, as a place name only. */
    val position: BandPosition = BandPosition.None
) {
    /** The empty state: read fine, and the band has never said anything. */
    val showsNoData: Boolean get() = !isLoading && errorMessage == null && !hasReported
}

/**
 * The band's latest non-tracking alert, its age (null when its timestamp is
 * unreadable) and its place name once the alert screens have found one.
 */
data class LastAlert(
    val alert: Alert,
    val elapsed: Elapsed?,
    val placeName: String?
)

/**
 * What the "Last known position" line says. **Never coordinates.**
 *
 * Only an alert's position is ever named, by the name the alert screens
 * already asked the geocoder for. A tracking update's position is never sent
 * to the geocoder (the Privacy Notice covers alert positions only), so while
 * one is newer the line points to the map instead.
 */
sealed interface BandPosition {

    /** The band has never sent a fix. */
    object None : BandPosition

    /** An alert's position, named. */
    data class Named(val name: String) : BandPosition

    /** An alert's position with no name: not looked up yet, or none exists. */
    object Unnamed : BandPosition

    /** The newest fix is a tracking update: the band is moving. */
    object Moving : BandPosition

    companion object {
        /**
         * **The one rule for naming the band's position**, shared by the
         * Device tab and Track's profile card (2026-12-11): only an alert's
         * position is named, and only by a name the alert screens already
         * found for it ([placeNames], keyed by
         * [AlertPlaces.keyOf][com.example.guardband.ui.alert.AlertPlaces.keyOf]).
         * A tracking update's position is never sent to the geocoder, so it
         * reads as [Moving]. Nothing here looks anything up.
         */
        fun of(
            location: Alert.Location?,
            fromTracking: Boolean,
            placeNames: Map<String, String>
        ): BandPosition {
            if (location == null) return None
            if (fromTracking) return Moving
            return placeNames[AlertPlaces.keyOf(location)]?.let(::Named) ?: Unnamed
        }
    }
}

/** The connected-account card. */
data class ConnectedAccount(
    val signInMethod: SignInMethod,
    /** Google accounts always count as verified ([com.example.guardband.ui.account.EmailVerification]). */
    val emailVerified: Boolean
)

/** How the account signs in, from its providers. */
enum class SignInMethod { EMAIL, GOOGLE, EMAIL_AND_GOOGLE, UNKNOWN }

