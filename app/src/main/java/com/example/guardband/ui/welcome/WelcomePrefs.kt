package com.example.guardband.ui.welcome

import android.content.Context
import android.content.SharedPreferences

/**
 * Whether this phone has been through the Welcome screen (2026-12-10). Per
 * phone, not per account: the screen is for a fresh install, before anyone
 * signs in. One boolean; nothing about the user is stored.
 *
 * Clearing the app's data, or reinstalling it, shows Welcome again. Android
 * Auto Backup is on with the default rules, so a reinstall that restores a
 * backup restores this too and skips it.
 */
interface WelcomePrefs {
    /** True once Get started has been tapped on this phone. */
    fun isSeen(): Boolean
    fun markSeen()

    companion object {
        /** The live store. `RepositoryProvider` holds no Context, so callers that have one build it. */
        fun from(context: Context): WelcomePrefs =
            SharedPreferencesWelcomePrefs(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            )

        private const val FILE_NAME = "welcome"
    }
}

class SharedPreferencesWelcomePrefs(
    private val prefs: SharedPreferences
) : WelcomePrefs {

    override fun isSeen(): Boolean = prefs.getBoolean(KEY_SEEN, false)

    override fun markSeen() {
        prefs.edit().putBoolean(KEY_SEEN, true).apply()
    }

    private companion object {
        const val KEY_SEEN = "seen"
    }
}
