package com.example.guardband.ui.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picker's list: the phone's sound first and default, stable keys, five bundled tones. */
class AlarmSoundTest {

    @Test
    fun `the default is the phone's alarm sound, first in the list`() {
        assertEquals(AlarmSound.PHONE_DEFAULT, AlarmSound.DEFAULT)
        assertEquals(AlarmSound.PHONE_DEFAULT, AlarmSound.entries.first())
        assertNull(AlarmSound.PHONE_DEFAULT.rawRes)
    }

    @Test
    fun `every other sound is a bundled tone`() {
        val bundled = AlarmSound.entries.drop(1)
        assertEquals(5, bundled.size)
        assertTrue(bundled.all { it.rawRes != null })
        assertEquals(bundled.size, bundled.map { it.rawRes }.toSet().size)
    }

    @Test
    fun `the stored keys never change`() {
        assertEquals(
            listOf("phone_default", "siren", "pulse", "two_tone", "chime", "buzzer"),
            AlarmSound.entries.map { it.key }
        )
    }

    @Test
    fun `each key reads back as its sound`() {
        AlarmSound.entries.forEach { assertEquals(it, AlarmSound.fromKey(it.key)) }
    }

    @Test
    fun `nothing saved reads as the default`() {
        assertEquals(AlarmSound.DEFAULT, AlarmSound.fromKey(null))
    }

    @Test
    fun `a key no build knows reads as the default`() {
        assertEquals(AlarmSound.DEFAULT, AlarmSound.fromKey("klaxon"))
        assertEquals(AlarmSound.DEFAULT, AlarmSound.fromKey(""))
        assertEquals(AlarmSound.DEFAULT, AlarmSound.fromKey("SIREN"))
    }
}
