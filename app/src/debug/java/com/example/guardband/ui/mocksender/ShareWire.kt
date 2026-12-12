package com.example.guardband.ui.mocksender

import com.example.guardband.data.repository.BandContactsCopy
import java.util.Locale

/**
 * TEMPORARY, until the firmware does it (feature/web-share, 2026-12-12).
 *
 * The three bodies a band writes to its live incident page,
 * `shares/{token}`, over the REST API. **This is the firmware's reference**,
 * as [PanicSmsText] is for the text: docs/web-share.md repeats each body,
 * and RTDBS-RULES.md (`shares/$token`) checks them.
 *
 * - [start]: a `PUT` of the whole node on a panic. It replaces whatever an
 *   earlier incident left, trail included.
 * - [update]: a multi-path `PATCH` on each tracking update, about 250 bytes.
 *   The trail is a ring of [TRAIL_SLOTS] slots keyed `sequenceId % 60`, so
 *   the band keeps no trail of its own and a retried write lands on the same
 *   slot. With no fix, only the battery and the sequence move.
 * - [end]: a `PATCH` on a cancel, or when tracking's 30 minutes are over:
 *   `ENDED`, and every position field removed (`null` deletes it), so the
 *   page's data holds no location once the incident is over.
 *
 * Every time is the server's (`{".sv":"timestamp"}`): the rules refuse any
 * `updatedAt` but the server's now, which is what makes the page's 2-hour
 * expiry enforceable whatever the band's clock says.
 *
 * Built by hand, not with org.json, so the tests run on the plain JVM.
 */
object ShareWire {

    const val SCHEMA_VERSION = "1.0"
    const val TRAIL_SLOTS = 60

    private const val TS = """{".sv":"timestamp"}"""

    /** The trail slot for [sequenceId]. */
    fun slot(sequenceId: Int): Int = Math.floorMod(sequenceId, TRAIL_SLOTS)

    /** The panic: the whole node. [wearerName] is the band copy's; absent, the page says "a GuardBand wearer". */
    fun start(
        wearerName: String?,
        lat: Double,
        lng: Double,
        accuracyMeters: Double?,
        battery: Int,
        sequenceId: Int
    ): String {
        val fields = mutableListOf(
            "\"schemaVersion\":\"$SCHEMA_VERSION\"",
            "\"status\":\"ACTIVE\""
        )
        BandContactsCopy.wearerFirstName(wearerName)?.let { fields += "\"name\":${quote(it)}" }
        fields += listOf("\"startedAt\":$TS", "\"updatedAt\":$TS")
        fields += position(lat, lng, accuracyMeters)
        fields += listOf(
            "\"battery\":${battery.coerceIn(0, 100)}",
            "\"sequenceId\":$sequenceId",
            "\"trail\":{\"${slot(sequenceId)}\":${point(lat, lng)}}"
        )
        return "{${fields.joinToString(",")}}"
    }

    /** One tracking update; [lat] or [lng] null means no fix (the last position stays). */
    fun update(lat: Double?, lng: Double?, accuracyMeters: Double?, battery: Int, sequenceId: Int): String {
        val fields = mutableListOf("\"updatedAt\":$TS")
        if (lat != null && lng != null) {
            fields += position(lat, lng, accuracyMeters)
            fields += "\"trail/${slot(sequenceId)}\":${point(lat, lng)}"
        }
        fields += listOf("\"battery\":${battery.coerceIn(0, 100)}", "\"sequenceId\":$sequenceId")
        return "{${fields.joinToString(",")}}"
    }

    /** The end: ENDED, and no position left behind. */
    fun end(): String =
        "{\"status\":\"ENDED\",\"endedAt\":$TS,\"updatedAt\":$TS," +
            "\"lat\":null,\"lng\":null,\"accuracyMeters\":null,\"locatedAt\":null,\"trail\":null}"

    private fun position(lat: Double, lng: Double, accuracyMeters: Double?): List<String> =
        listOfNotNull(
            "\"lat\":${coordinate(lat)}",
            "\"lng\":${coordinate(lng)}",
            accuracyMeters?.takeIf { it.isFinite() && it >= 0 }?.let { "\"accuracyMeters\":${String.format(Locale.US, "%.1f", it)}" },
            "\"locatedAt\":$TS"
        )

    private fun point(lat: Double, lng: Double): String =
        "{\"lat\":${coordinate(lat)},\"lng\":${coordinate(lng)},\"t\":$TS}"

    /** Six decimals (about 0.1 m), always with a dot. */
    private fun coordinate(value: Double): String = String.format(Locale.US, "%.6f", value)

    /** A JSON string literal. */
    internal fun quote(value: String): String {
        val out = StringBuilder("\"")
        for (c in value) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c < ' ' -> out.append(String.format(Locale.US, "\\u%04x", c.code))
                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }
}
