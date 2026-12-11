package com.example.guardband.ui.notifications

import android.content.Context
import android.content.SharedPreferences

/**
 * The Circles in which this phone has seen the account as a primary guardian
 * ([PrimaryPromotions]), per account, so a promotion is asked about once.
 * On the phone only (SharedPreferences `primary_prompts`): Circle ids, which
 * are band ids the account can already read, and nothing about any person.
 * Never in Firebase.
 */
interface PrimaryPromptStore {
    fun seen(uid: String): Set<String>
    fun setSeen(uid: String, circleIds: Set<String>)

    companion object {
        /** The live store. `RepositoryProvider` holds no Context, so callers that have one build it. */
        fun from(context: Context): PrimaryPromptStore =
            SharedPreferencesPrimaryPromptStore(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            )

        private const val FILE_NAME = "primary_prompts"
    }
}

class SharedPreferencesPrimaryPromptStore(
    private val prefs: SharedPreferences
) : PrimaryPromptStore {

    override fun seen(uid: String): Set<String> =
        prefs.getStringSet(KEY_PREFIX + uid, null)?.toSet().orEmpty()

    /** A copy goes in: SharedPreferences must not be handed a set it may still hold. */
    override fun setSeen(uid: String, circleIds: Set<String>) {
        prefs.edit().putStringSet(KEY_PREFIX + uid, HashSet(circleIds)).apply()
    }

    private companion object {
        const val KEY_PREFIX = "seen_"
    }
}
