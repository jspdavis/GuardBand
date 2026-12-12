package com.example.guardband.ui.notifications

import com.example.guardband.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** The chosen tone first, then always the phone's chain the alarm used before. */
class AlarmSoundCandidatesTest {

    private val phoneChain = listOf(
        AlarmSoundSource.PhoneDefault.ALARM,
        AlarmSoundSource.PhoneDefault.RINGTONE,
        AlarmSoundSource.PhoneDefault.NOTIFICATION
    )

    @Test
    fun `the phone's alarm sound is exactly the chain played before the picker`() {
        assertEquals(phoneChain, AlarmSoundCandidates.of(AlarmSound.PHONE_DEFAULT))
        assertEquals(phoneChain, AlarmSoundCandidates.PHONE_CHAIN)
    }

    @Test
    fun `a bundled tone comes first, with the phone's chain behind it`() {
        assertEquals(
            listOf(AlarmSoundSource.Bundled(R.raw.alarm_siren)) + phoneChain,
            AlarmSoundCandidates.of(AlarmSound.SIREN)
        )
    }

    @Test
    fun `every sound ends with the phone's chain, so none can be silent alone`() {
        AlarmSound.entries.forEach { sound ->
            assertEquals(phoneChain, AlarmSoundCandidates.of(sound).takeLast(3))
        }
    }

    @Test
    fun `each bundled tone tries its own file`() {
        AlarmSound.entries.filter { it.rawRes != null }.forEach { sound ->
            assertEquals(AlarmSoundSource.Bundled(sound.rawRes!!), AlarmSoundCandidates.of(sound).first())
        }
    }
}
