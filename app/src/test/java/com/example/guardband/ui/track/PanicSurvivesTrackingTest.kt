package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.repository.AlertRepository
import com.example.guardband.data.repository.InMemoryAlertRepository
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAlertRepository.Companion.alert
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.alert.AlertViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/**
 * **A panic stays on screen however long the band tracks after it**
 * (2026-12-11, Phase 1 of the always-pin work).
 *
 * One panic, then 200 tracking updates: 16 min 40 s of the Mock Sender's 5 s
 * walk, twice what the old 100-entry raw window could hold. The history goes
 * through the same window logic the Firebase repository uses
 * ([InMemoryAlertRepository.observeAlerts], [AlertWindow][com.example.guardband.data.repository.AlertWindow]),
 * into the host's [AlertViewModel], and from there to Track as
 * `TrackFragment` hands it over.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PanicSurvivesTrackingTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val band = "guardband-001"

    private val history: List<Alert> =
        listOf(alert(1, "PANIC", deviceId = band)) +
            (2L..201L).map { alert(it, "TRACKING_UPDATE", deviceId = band) }

    private val repository = InMemoryAlertRepository(band, MutableStateFlow(history))

    @Test
    fun `the old raw window loses the panic, which is the bug this fixes`() = runTest {
        val raw = repository.observeAlertHistory(AlertRepository.DEFAULT_HISTORY_WINDOW).first().getOrThrow()

        assertFalse(raw.alerts.any { it.sequenceId == 1L })
    }

    @Test
    fun `after 200 tracking updates the panic is still in recent, history and bandPanic`() = runTest {
        val alerts = AlertViewModel(repository)
        advanceUntilIdle()
        val state = alerts.uiState.value

        assertEquals(listOf(1L), state.recent.map { it.sequenceId })
        assertEquals(listOf(1L), state.history.map { it.sequenceId })
        assertEquals(1L, state.latest?.sequenceId)

        val track = TrackViewModel(
            FakeAlertRepository(),
            FakeAuthRepository(signedIn = true),
            FakeMapLayerPrefs(),
            staleTicks = emptyFlow()
        )
        advanceUntilIdle()
        track.onAlertsChanged(state.history)

        assertEquals(1L, track.uiState.value.bandPanic?.sequenceId)
        val signal = track.uiState.value.signal as TrackSignal.Latest
        assertEquals(1L, signal.alert.sequenceId)
    }

    @Test
    fun `the newest located message is the last tracking update, not bound to the window`() = runTest {
        val located = repository.observeLatestLocated().first().getOrThrow()

        assertEquals(201L, located?.sequenceId)
    }
}
