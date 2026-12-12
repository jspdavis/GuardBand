package com.example.guardband.testing

import com.example.guardband.ui.notifications.AlarmSound
import com.example.guardband.ui.notifications.AlarmSoundPrefs

/** In-memory [AlarmSoundPrefs]: the chosen sound, nothing on disk. */
class FakeAlarmSoundPrefs(
    override var choice: AlarmSound = AlarmSound.DEFAULT
) : AlarmSoundPrefs
