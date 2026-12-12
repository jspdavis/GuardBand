package com.example.guardband.ui.contacts

/**
 * The Safety tab's Live tracking link card (feature/web-share, 2026-12-12;
 * docs/web-share.md): the link to the page the wearer's band publishes
 * during a panic.
 */
data class TrackingLinkUiState(
    val link: TrackingLink = TrackingLink.Loading
)

/** What the card shows. */
sealed interface TrackingLink {

    /** The first read is under way: the card stays hidden. */
    object Loading : TrackingLink

    /** The account wears no band (a guardian, or not paired yet): no card. */
    object Hidden : TrackingLink

    /** The band's link, Share and Copy. [url] holds the token: shown, never logged. */
    data class Ready(val url: String) : TrackingLink

    /**
     * Could not be read or written (offline, or a ruleset without
     * `shareToken`): one line and Retry.
     */
    object Failed : TrackingLink
}

/** One-shot actions the Fragment carries out. */
sealed interface TrackingLinkEvent {

    /** The share sheet (`ACTION_SEND`) with [text]. */
    data class Share(val text: String) : TrackingLinkEvent

    /** The link on the clipboard, marked sensitive. */
    data class Copy(val url: String) : TrackingLinkEvent
}
