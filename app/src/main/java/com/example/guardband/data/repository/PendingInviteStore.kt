package com.example.guardband.data.repository

import android.content.SharedPreferences

/**
 * An invite code from a tapped `/join` link, held on this phone until the
 * account can use it: after sign-in, consent and the role step, a guardian
 * meets it pre-filled on the join step, and an account that is already set
 * up is offered it once the Home gate opens.
 *
 * **Per phone, not per account**, like the display setting: the link was
 * tapped on this phone. Every sign-out clears it, so the next account on the
 * phone is not offered somebody else's invite. A code older than
 * [InviteCode.TTL_MS] is never handed out: it cannot be redeemed any more.
 *
 * The code is never logged.
 */
interface PendingInviteStore {

    /** Holds [code] (already normalised by [InviteCode]), replacing any other. */
    fun save(code: String, savedAtMillis: Long)

    /** The held code, or null when there is none or it is too old to use. */
    fun peek(nowMillis: Long): String?

    /** Forgets the held code: used, declined, or the account signed out. */
    fun clear()

    companion object {
        /**
         * Whether a code saved at [savedAtMillis] can still be offered at
         * [nowMillis]. A save "in the future" (the clock moved back) counts as
         * fresh rather than throwing the invite away.
         */
        fun isFresh(savedAtMillis: Long, nowMillis: Long): Boolean =
            nowMillis - savedAtMillis < InviteCode.TTL_MS
    }
}

/** [PendingInviteStore] on this phone's SharedPreferences. */
fun PendingInviteStore(prefs: SharedPreferences): PendingInviteStore =
    SharedPreferencesPendingInviteStore(prefs)

internal class SharedPreferencesPendingInviteStore(
    private val prefs: SharedPreferences
) : PendingInviteStore {

    override fun save(code: String, savedAtMillis: Long) {
        prefs.edit().putString(KEY_CODE, code).putLong(KEY_SAVED_AT, savedAtMillis).apply()
    }

    override fun peek(nowMillis: Long): String? {
        val code = prefs.getString(KEY_CODE, null)?.let(InviteCode::normalize) ?: return null
        val savedAt = prefs.getLong(KEY_SAVED_AT, 0L)
        if (!PendingInviteStore.isFresh(savedAt, nowMillis)) {
            clear()
            return null
        }
        return code
    }

    override fun clear() {
        prefs.edit().remove(KEY_CODE).remove(KEY_SAVED_AT).apply()
    }

    private companion object {
        const val KEY_CODE = "code"
        const val KEY_SAVED_AT = "saved_at"
    }
}
