package com.example.guardband.ui.notifications

import android.content.Context
import android.content.SharedPreferences

/**
 * The panic alarm sound chosen on this phone ([AlarmSound]). Per phone, not
 * per account, like the theme: it says nothing about anyone, so it stays
 * after a sign-out. On the phone only (SharedPreferences `alarm_sound`),
 * never in Firebase.
 *
 * Reading never fails: nothing saved, a key this build does not know, or a
 * value of the wrong type all read as [AlarmSound.DEFAULT], so a panic can
 * never go silent because of this setting.
 */
interface AlarmSoundPrefs {
    var choice: AlarmSound

    companion object {
        /** The live store. `RepositoryProvider` holds no Context, so callers that have one build it. */
        fun from(context: Context): AlarmSoundPrefs =
            SharedPreferencesAlarmSoundPrefs(
                context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            )

        private const val FILE_NAME = "alarm_sound"
    }
}

class SharedPreferencesAlarmSoundPrefs(
    private val prefs: SharedPreferences
) : AlarmSoundPrefs {

    override var choice: AlarmSound
        get() = AlarmSound.fromKey(
            try {
                prefs.getString(KEY_CHOICE, null)
            } catch (e: ClassCastException) {
                null
            }
        )
        set(value) = prefs.edit().putString(KEY_CHOICE, value.key).apply()

    private companion object {
        const val KEY_CHOICE = "choice"
    }
}
