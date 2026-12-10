package com.example.guardband.ui.track

import com.example.guardband.data.model.CircleMember
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.ui.alert.OnIt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The stub's "<name> is on it" (Batch C1): a panic only, named from the shown Circle. */
class TrackSignalOnItTest {

    private val members = listOf(CircleMember("uid-a", "Ana Cruz"))

    @Test
    fun `a panic someone acknowledged names them`() {
        val state = TrackUiState(
            signal = TrackSignal.Latest(alert(5, "PANIC"), elapsed = null),
            panicAcks = mapOf(5L to mapOf("uid-a" to 1L)),
            circleMembers = members
        )
        assertEquals(OnIt("Ana", 0), state.signalOnIt)
    }

    @Test
    fun `nobody on it, another panic's acknowledgement, or a check-in shows nothing`() {
        assertNull(TrackUiState(signal = TrackSignal.Latest(alert(5, "PANIC"), null), circleMembers = members).signalOnIt)
        assertNull(
            TrackUiState(
                signal = TrackSignal.Latest(alert(5, "PANIC"), null),
                panicAcks = mapOf(4L to mapOf("uid-a" to 1L)),
                circleMembers = members
            ).signalOnIt
        )
        assertNull(
            TrackUiState(
                signal = TrackSignal.Latest(alert(6, "CHECKIN"), null),
                panicAcks = mapOf(6L to mapOf("uid-a" to 1L)),
                circleMembers = members
            ).signalOnIt
        )
    }
}
