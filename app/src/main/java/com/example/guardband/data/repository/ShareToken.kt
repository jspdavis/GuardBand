package com.example.guardband.data.repository

import java.security.SecureRandom

/**
 * A band's share token (feature/web-share, 2026-12-12): the key of its live
 * incident page, `shares/{token}`, and the part after `#` in the tracking
 * link (`https://<host>/live#<token>`). One per band, permanent; the band's
 * owner writes it once at `devices/{band}/shareToken`, the band reads it and
 * mirrors its incidents there. docs/web-share.md is the contract.
 *
 * [BYTES] random bytes from [SecureRandom] (128 bits), base64url without
 * padding: [LENGTH] characters of `A-Z a-z 0-9 - _`, which need no escaping
 * in a URL, a fragment or an SMS (all are in the GSM alphabet). The rules
 * check the same shape (RTDBS-RULES.md, `shareToken` and `shares/$token`):
 * change one, change the other.
 *
 * **A token is a credential: never log it**, here or anywhere else.
 * Pure Kotlin (no android.util.Base64), so every case is a JVM test.
 */
object ShareToken {

    const val BYTES = 16
    const val LENGTH = 22

    /** The token's node under a band. */
    const val FIELD = "shareToken"

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val PATTERN = Regex("^[A-Za-z0-9_-]{$LENGTH}$")

    /** `devices/{band}/shareToken`, for a multi-path write. */
    fun path(band: String): String = "devices/$band/$FIELD"

    /** A new token from [random]. */
    fun generate(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(BYTES)
        random.nextBytes(bytes)
        return encode(bytes)
    }

    /** Whether [value] has a token's shape. Says nothing about whether any band uses it. */
    fun isValid(value: Any?): Boolean = value is String && PATTERN.matches(value)

    /** Base64url (RFC 4648 §5) without padding. */
    internal fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
            out.append(ALPHABET[b0 ushr 2])
            out.append(ALPHABET[((b0 and 0x03) shl 4) or (if (b1 < 0) 0 else b1 ushr 4)])
            if (b1 >= 0) out.append(ALPHABET[((b1 and 0x0F) shl 2) or (if (b2 < 0) 0 else b2 ushr 6)])
            if (b2 >= 0) out.append(ALPHABET[b2 and 0x3F])
            i += 3
        }
        return out.toString()
    }
}
