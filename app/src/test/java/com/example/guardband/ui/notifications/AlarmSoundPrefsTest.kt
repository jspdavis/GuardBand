package com.example.guardband.ui.notifications

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The saved choice survives a new store, and anything unreadable is the default. */
@RunWith(RobolectricTestRunner::class)
class AlarmSoundPrefsTest {

    private val prefs = RuntimeEnvironment.getApplication()
        .getSharedPreferences("alarm_sound_test", Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs.edit().clear().commit()
    }

    @Test
    fun `nothing saved reads as the phone's alarm sound`() {
        assertEquals(AlarmSound.PHONE_DEFAULT, SharedPreferencesAlarmSoundPrefs(prefs).choice)
    }

    @Test
    fun `a saved choice is read back by a new store on the same file`() {
        SharedPreferencesAlarmSoundPrefs(prefs).choice = AlarmSound.CHIME

        assertEquals(AlarmSound.CHIME, SharedPreferencesAlarmSoundPrefs(prefs).choice)
    }

    @Test
    fun `a later choice replaces the earlier one`() {
        val store = SharedPreferencesAlarmSoundPrefs(prefs)
        store.choice = AlarmSound.SIREN
        store.choice = AlarmSound.PHONE_DEFAULT

        assertEquals(AlarmSound.PHONE_DEFAULT, SharedPreferencesAlarmSoundPrefs(prefs).choice)
    }

    @Test
    fun `the stable key is what is stored`() {
        SharedPreferencesAlarmSoundPrefs(prefs).choice = AlarmSound.TWO_TONE

        assertEquals("two_tone", prefs.getString("choice", null))
    }

    @Test
    fun `an unknown saved key reads as the default`() {
        prefs.edit().putString("choice", "a_tone_from_a_newer_build").commit()

        assertEquals(AlarmSound.DEFAULT, SharedPreferencesAlarmSoundPrefs(prefs).choice)
    }

    @Test
    fun `a value of the wrong type reads as the default`() {
        prefs.edit().putInt("choice", 3).commit()

        assertEquals(AlarmSound.DEFAULT, SharedPreferencesAlarmSoundPrefs(prefs).choice)
    }
}
