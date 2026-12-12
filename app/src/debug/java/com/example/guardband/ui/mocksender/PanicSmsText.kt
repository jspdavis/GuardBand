package com.example.guardband.ui.mocksender

import com.example.guardband.data.repository.BandContactsCopy
import java.util.Locale

/**
 * The text the band texts each contact when its wearer presses panic
 * (2026-12-09, approved wording). **This is the firmware's spec**: the band
 * must build exactly this text, and docs/mock-sender-and-receiver.md §9
 * repeats it for the firmware author. Pure Kotlin, so every case is tested.
 *
 * With a fix:
 * `GuardBand alert: Ana pressed their panic button. Location: https://maps.google.com/?q=10.31570,123.88540`
 *
 * Without one:
 * `GuardBand alert: Ana pressed their panic button. Location unavailable (no GPS fix).`
 *
 * **With the band's tracking link** (feature/web-share, 2026-12-12, option
 * B: the live page first, the Maps link kept as the fallback that works
 * with SMS alone; docs/web-share.md):
 * `GuardBand alert: Ana pressed their panic button. Live location: https://guardband-aae65.web.app/live#<token> Map: https://maps.google.com/?q=10.31570,123.88540`
 * and without a fix, `… Live location: <link> Location unavailable (no GPS fix).`
 * It takes two SMS parts (about 170 GSM-7 characters with a short name),
 * which phones show joined. A band with no token sends the text above.
 *
 * The name is the copy's `wearerName` (a first name, at most 40 characters),
 * or [FALLBACK_NAME] when the copy has none. Coordinates have 5 decimals
 * (about 1 m), always with a dot.
 *
 * [measure] says how many SMS parts the text takes: a name outside the GSM
 * alphabet (an emoji, most non-Latin scripts) switches the whole message to
 * UCS-2, and the limit drops from 160 to 70 characters. Over one part, the
 * band sends a concatenated message.
 */
object PanicSmsText {

    const val FALLBACK_NAME = "the wearer of this GuardBand"
    const val NO_FIX = "Location unavailable (no GPS fix)."

    /**
     * The full message for [wearerName] at [lat], [lng] (either null: no
     * fix), with the band's tracking link [liveLink] when it has one.
     */
    fun text(wearerName: String?, lat: Double?, lng: Double?, liveLink: String? = null): String =
        compose(nameOf(wearerName), locationLink(lat, lng), liveLink)

    /**
     * The message around [name], [link] (null: no fix) and [liveLink] (null:
     * no tracking link). The Logcat line passes placeholders here, so it
     * never holds a name, a coordinate or a token.
     */
    fun compose(name: String, link: String?, liveLink: String? = null): String {
        val opening = "GuardBand alert: $name pressed their panic button. "
        if (liveLink == null) return opening + if (link != null) "Location: $link" else NO_FIX
        return opening + "Live location: $liveLink " + if (link != null) "Map: $link" else NO_FIX
    }

    /** The name the text uses: the copy's first name, or [FALLBACK_NAME]. */
    fun nameOf(wearerName: String?): String =
        BandContactsCopy.wearerFirstName(wearerName) ?: FALLBACK_NAME

    /** The map link, or null when there is no usable fix. */
    fun locationLink(lat: Double?, lng: Double?): String? {
        if (lat == null || lng == null) return null
        if (!lat.isFinite() || !lng.isFinite()) return null
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        return String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", lat, lng)
    }

    enum class Encoding { GSM_7, UCS_2 }

    /** How a message is sent: its encoding, its length in that encoding's units, and its parts. */
    data class Size(val encoding: Encoding, val units: Int, val parts: Int)

    /**
     * GSM 03.38: 160 septets in one part, 153 per part when concatenated
     * (the header takes the rest); an extension character takes two
     * septets. Anything outside the alphabet makes the message UCS-2: 70
     * UTF-16 units in one part, 67 per part.
     */
    fun measure(text: String): Size {
        var septets = 0
        for (c in text) {
            septets += when {
                GSM_BASIC.indexOf(c) >= 0 -> 1
                GSM_EXTENSION.indexOf(c) >= 0 -> 2
                else -> return ucs2(text)
            }
        }
        val parts = if (septets <= GSM_SINGLE) 1 else ceilDiv(septets, GSM_MULTI)
        return Size(Encoding.GSM_7, septets, parts)
    }

    private fun ucs2(text: String): Size {
        val units = text.length
        val parts = if (units <= UCS2_SINGLE) 1 else ceilDiv(units, UCS2_MULTI)
        return Size(Encoding.UCS_2, units, parts)
    }

    private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

    private const val GSM_SINGLE = 160
    private const val GSM_MULTI = 153
    private const val UCS2_SINGLE = 70
    private const val UCS2_MULTI = 67

    /** The GSM 03.38 default alphabet. */
    private const val GSM_BASIC =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?" +
            "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"

    /** Its extension table: each costs an escape plus the character. */
    private const val GSM_EXTENSION = "^{}\\[~]|€\u000C"
}
