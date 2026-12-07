package com.example.guardband.ui.track

import android.content.Context
import android.content.SharedPreferences

/**
 * Whether the "Add an emergency contact" prompt on Track was dismissed, per
 * account on this phone (2026-12-06). The prompt is a nudge, never a gate:
 * a dismissal holds while the list stays empty, and is cleared once the
 * account has a contact again, so deleting down to none brings it back. The
 * key is a hash of the account id, not the id itself; nothing else is stored.
 */
interface ContactPromptPrefs {
    fun isDismissed(uid: String): Boolean
    fun dismiss(uid: String)
    fun clear(uid: String)

    companion object {
        /** The live store. `RepositoryProvider` holds no Context, so callers that have one build it. */
        fun from(context: Context): ContactPromptPrefs =
            SharedPreferencesContactPromptPrefs(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            )

        /** The stored key for [uid]: a hash, so the file never holds an account id. */
        fun keyFor(uid: String): String = "dismissed_" + Integer.toHexString(uid.hashCode())

        private const val FILE_NAME = "contact_prompt"
    }
}

class SharedPreferencesContactPromptPrefs(
    private val prefs: SharedPreferences
) : ContactPromptPrefs {

    override fun isDismissed(uid: String): Boolean =
        prefs.getBoolean(ContactPromptPrefs.keyFor(uid), false)

    override fun dismiss(uid: String) {
        prefs.edit().putBoolean(ContactPromptPrefs.keyFor(uid), true).apply()
    }

    override fun clear(uid: String) {
        prefs.edit().remove(ContactPromptPrefs.keyFor(uid)).apply()
    }
}
