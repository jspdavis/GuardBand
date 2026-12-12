package com.example.guardband.ui.notifications

import androidx.annotation.RawRes

/** One sound [AlarmPlayer] may try, before it is turned into a `Uri`. */
sealed interface AlarmSoundSource {
    /** A tone bundled in `res/raw`. */
    data class Bundled(@RawRes val resId: Int) : AlarmSoundSource

    /** One of the phone's own default sounds (`RingtoneManager.TYPE_*`). */
    enum class PhoneDefault : AlarmSoundSource { ALARM, RINGTONE, NOTIFICATION }
}

/**
 * The sounds [AlarmPlayer] tries for an [AlarmSound], in order, until one
 * plays (pure, so it is tested without a phone).
 *
 * Always ends with [PHONE_CHAIN], the list the alarm played before the
 * picker existed: a bundled tone that fails to load falls back to the
 * phone's alarm sound, then its ringtone, then its notification sound.
 * [AlarmSound.PHONE_DEFAULT] is that chain alone, unchanged.
 */
object AlarmSoundCandidates {

    val PHONE_CHAIN: List<AlarmSoundSource> = listOf(
        AlarmSoundSource.PhoneDefault.ALARM,
        AlarmSoundSource.PhoneDefault.RINGTONE,
        AlarmSoundSource.PhoneDefault.NOTIFICATION
    )

    fun of(sound: AlarmSound): List<AlarmSoundSource> =
        listOfNotNull<AlarmSoundSource>(sound.rawRes?.let { AlarmSoundSource.Bundled(it) }) + PHONE_CHAIN
}
