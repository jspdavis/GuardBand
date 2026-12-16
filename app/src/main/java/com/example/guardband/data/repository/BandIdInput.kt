package com.example.guardband.data.repository

/**
 * Reads a band id out of what the user gave the app. **The one place that
 * decides what a band id looks like**, pure so it is a plain JVM test.
 *
 * The input is typed (or pasted): the id the mock sender shows, or the one
 * the firmware's `STATUS` and `PAIR` print. Or it is scanned (2026-12-16):
 * the band's OLED shows a QR code of [SCAN_PREFIX] and the id
 * (`firmware/guardband_band`, docs/device-pairing.md §11). A band id is a
 * Firebase anonymous uid (28 letters and digits). The retired demo band,
 * `guardband-001`, still has the shape of one; [BandRepository.claimBand]
 * refuses it.
 *
 * Case is kept: Firebase uids are case-sensitive.
 */
object BandIdInput {

    /**
     * What the band's QR code starts with. Short, so "GB:" and a 28-character
     * uid fit a QR code small enough for the band's 64-pixel-high screen.
     * The firmware's `QR_PREFIX` must match.
     */
    const val SCAN_PREFIX = "GB:"

    /** Letters, digits, `-` and `_`: safe as an RTDB key, and every id a band has. */
    private val BAND_ID = Regex("^[A-Za-z0-9_-]{4,64}$")

    /**
     * The band id in typed [text], or null when it cannot be one. A pasted
     * QR payload ([SCAN_PREFIX] and the id) is read too.
     */
    fun deviceIdOf(text: String): String? {
        val trimmed = text.trim()
        val id = if (trimmed.startsWith(SCAN_PREFIX, ignoreCase = true)) {
            trimmed.substring(SCAN_PREFIX.length).trim()
        } else {
            trimmed
        }
        return id.takeIf { BAND_ID.matches(it) }
    }

    /**
     * The band id in a scanned QR code's [text], or null when the code is not
     * a band's. The prefix is **required** here: any QR code that happens to
     * hold a short word would otherwise pass as a band id.
     */
    fun fromScan(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith(SCAN_PREFIX, ignoreCase = true)) return null
        return deviceIdOf(trimmed)
    }
}
