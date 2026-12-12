package com.example.guardband.ui.home

import android.content.Context
import android.content.SharedPreferences
import com.example.guardband.ui.notifications.PanicKey

/**
 * The panics this phone has already taken the account to Track for, or
 * opened from a notification ([PanicAutoNav]'s "once per panic"), per
 * account, so neither a restarted listener nor process death jumps for the
 * same panic twice.
 *
 * On the phone only (SharedPreferences `panic_nav`): band ids and panic
 * numbers, as the alert watch's high-water marks already keep, never a time,
 * a place or a person. The newest [MAX_KEPT] per account.
 */
interface PanicNavStore {
    fun isHandled(uid: String, key: PanicKey): Boolean
    fun markHandled(uid: String, key: PanicKey)

    companion object {
        /** How many handled panics each account keeps; older ones fall off. */
        const val MAX_KEPT = 20

        /** The live store. `RepositoryProvider` holds no Context, so callers that have one build it. */
        fun from(context: Context): PanicNavStore =
            SharedPreferencesPanicNavStore(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            )

        private const val FILE_NAME = "panic_nav"
    }
}

class SharedPreferencesPanicNavStore(
    private val prefs: SharedPreferences
) : PanicNavStore {

    override fun isHandled(uid: String, key: PanicKey): Boolean = encode(key) in read(uid)

    override fun markHandled(uid: String, key: PanicKey) {
        val entry = encode(key)
        val kept = (read(uid) - entry + entry).takeLast(PanicNavStore.MAX_KEPT)
        prefs.edit().putString(KEY_PREFIX + uid, kept.joinToString(SEPARATOR)).apply()
    }

    /** Oldest first, in the order they were handled. */
    private fun read(uid: String): List<String> =
        prefs.getString(KEY_PREFIX + uid, null)
            ?.split(SEPARATOR)
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    private fun encode(key: PanicKey) = "${key.bandId}#${key.sequenceId}"

    private companion object {
        const val KEY_PREFIX = "handled_"
        const val SEPARATOR = "\n"
    }
}
