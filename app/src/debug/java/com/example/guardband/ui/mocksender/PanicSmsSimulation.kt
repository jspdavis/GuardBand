package com.example.guardband.ui.mocksender

/**
 * What the band would text on a panic, from its cached copy (2026-12-09).
 * The phone sends no SMS (no `SEND_SMS`, by decision): it shows the lines.
 *
 * Two outputs, built apart on purpose:
 * - [Result.screen]: the full lines, recipient name, number and text with
 *   the real map link, for the person holding the phone.
 * - [Result.log]: one line per recipient for Logcat, with the number masked
 *   ([mask]: `+63917•••4567`), the wearer's name as `<wearer>` and the link
 *   as `<location link>`, the tracking link as `<tracking link>`. The log
 *   path is built by [PanicSmsText.compose] from placeholders, and never
 *   receives a name, a full number, a coordinate or a share token, so it
 *   cannot print one (PanicSmsSimulationTest checks).
 *
 * Recipients come only from the band's copy ([BandContactsCache]), never
 * from the account's private contacts: that is all the band can read.
 */
object PanicSmsSimulation {

    data class Result(val screen: List<String>, val log: List<String>)

    fun simulate(
        recipients: List<BandContactsWire.Recipient>,
        wearerName: String?,
        lat: Double?,
        lng: Double?,
        /** The band's tracking link (feature/web-share), or null when it has no token. */
        liveLink: String? = null
    ): Result {
        val text = PanicSmsText.text(wearerName, lat, lng, liveLink)
        val size = PanicSmsText.measure(text)
        val parts = partsLabel(size)

        val screen = recipients.map { "Would send to ${it.name} (${it.phone}), $parts:\n$text" }
        val log = logLines(
            recipients.map { it.phone },
            hasFix = PanicSmsText.locationLink(lat, lng) != null,
            hasLiveLink = liveLink != null,
            size = size
        )
        return Result(screen, log)
    }

    /**
     * The Logcat lines: built from masked numbers and placeholders only.
     * [phones] are masked before anything else touches them.
     */
    private fun logLines(phones: List<String>, hasFix: Boolean, hasLiveLink: Boolean, size: PanicSmsText.Size): List<String> {
        val template = PanicSmsText.compose(LOG_NAME, if (hasFix) LOG_LINK else null, if (hasLiveLink) LOG_LIVE_LINK else null)
        val parts = partsLabel(size)
        if (phones.isEmpty()) return listOf("panic: no recipients in the band's copy, nothing would be sent")
        return phones.map(::mask).map { masked -> "would send to $masked, $parts: $template" }
    }

    private fun partsLabel(size: PanicSmsText.Size): String {
        val encoding = if (size.encoding == PanicSmsText.Encoding.GSM_7) "GSM-7" else "UCS-2"
        return "${size.parts} part${if (size.parts == 1) "" else "s"}, $encoding, ${size.units} units"
    }

    /**
     * `+639171234567` → `+63917•••4567`: the country and network code, and
     * the last four digits. Anything shorter than 10 characters is masked
     * whole.
     */
    fun mask(phone: String): String =
        if (phone.length < 10) "•••" else phone.take(6) + "•••" + phone.takeLast(4)

    const val LOG_NAME = "<wearer>"
    const val LOG_LINK = "<location link>"
    const val LOG_LIVE_LINK = "<tracking link>"
}
