package com.example.guardband.ui.notifications

import com.example.guardband.testing.FakeAlarmSoundPrefs
import com.example.guardband.testing.FakeAlertNotificationPrefs
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Alert notifications screen's panic alarm sound picker: the saved
 * choice, a row tap selecting and previewing, the play button previewing
 * only, and the preview's ends: its own timer, another sound, a hidden
 * screen, a real alarm. None starts while a real alarm rings.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertNotificationsAlarmSoundTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sounds = FakeAlarmSoundPrefs()
    private val ringing = MutableStateFlow(false)

    private fun viewModel() = AlertNotificationsViewModel(FakeAlertNotificationPrefs(), sounds, ringing)

    private val previewMs = AlertNotificationsViewModel.PREVIEW_MS

    // --- The choice ------------------------------------------------------------

    @Test
    fun `with nothing saved the phone's alarm sound is selected`() {
        val state = viewModel().uiState.value

        assertEquals(AlarmSound.PHONE_DEFAULT, state.selectedSound)
        assertNull(state.previewing)
        assertFalse(state.previewBlocked)
    }

    @Test
    fun `every sound is listed, the phone's first`() {
        assertEquals(AlarmSound.entries, viewModel().uiState.value.alarmSounds)
    }

    @Test
    fun `the saved choice is selected when the screen opens`() {
        sounds.choice = AlarmSound.CHIME

        assertEquals(AlarmSound.CHIME, viewModel().uiState.value.selectedSound)
    }

    @Test
    fun `a row tap saves the sound, selects it and previews it`() = runTest {
        val vm = viewModel()
        runCurrent()

        vm.onSoundSelected(AlarmSound.SIREN)

        assertEquals(AlarmSound.SIREN, sounds.choice)
        assertEquals(AlarmSound.SIREN, vm.uiState.value.selectedSound)
        assertEquals(AlarmSound.SIREN, vm.uiState.value.previewing)
    }

    @Test
    fun `tapping the selected row again previews it and keeps it`() = runTest {
        sounds.choice = AlarmSound.PULSE
        val vm = viewModel()
        runCurrent()

        vm.onSoundSelected(AlarmSound.PULSE)

        assertEquals(AlarmSound.PULSE, sounds.choice)
        assertEquals(AlarmSound.PULSE, vm.uiState.value.previewing)
    }

    @Test
    fun `the play button previews without changing the choice`() = runTest {
        sounds.choice = AlarmSound.CHIME
        val vm = viewModel()
        runCurrent()

        vm.onPreviewToggled(AlarmSound.BUZZER)

        assertEquals(AlarmSound.BUZZER, vm.uiState.value.previewing)
        assertEquals(AlarmSound.CHIME, vm.uiState.value.selectedSound)
        assertEquals(AlarmSound.CHIME, sounds.choice)
    }

    // --- How a preview ends --------------------------------------------------------

    @Test
    fun `a preview stops by itself after a few seconds`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        advanceTimeBy(previewMs - 1)
        assertEquals(AlarmSound.SIREN, vm.uiState.value.previewing)

        advanceTimeBy(2)
        assertNull(vm.uiState.value.previewing)
    }

    @Test
    fun `the play button on the playing sound stops it`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        vm.onPreviewToggled(AlarmSound.SIREN)

        assertNull(vm.uiState.value.previewing)
    }

    @Test
    fun `another sound replaces the playing one and gets its own full time`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)
        advanceTimeBy(previewMs - 1_000)

        vm.onPreviewToggled(AlarmSound.CHIME)
        assertEquals(AlarmSound.CHIME, vm.uiState.value.previewing)

        // The first sound's timer would have ended it here.
        advanceTimeBy(1_500)
        assertEquals(AlarmSound.CHIME, vm.uiState.value.previewing)

        advanceTimeBy(previewMs)
        assertNull(vm.uiState.value.previewing)
    }

    @Test
    fun `a row tap during a preview switches to the tapped sound`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        vm.onSoundSelected(AlarmSound.TWO_TONE)

        assertEquals(AlarmSound.TWO_TONE, vm.uiState.value.previewing)
    }

    @Test
    fun `hiding the screen stops the preview, and it does not come back`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        vm.onScreenHidden()
        assertNull(vm.uiState.value.previewing)

        advanceTimeBy(previewMs * 2)
        vm.onScreenShown(notificationsAllowed = true)
        assertNull(vm.uiState.value.previewing)
    }

    @Test
    fun `hiding the screen keeps the choice`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onSoundSelected(AlarmSound.BUZZER)

        vm.onScreenHidden()

        assertEquals(AlarmSound.BUZZER, vm.uiState.value.selectedSound)
        assertEquals(AlarmSound.BUZZER, sounds.choice)
    }

    // --- A real alarm ----------------------------------------------------------------

    @Test
    fun `a real alarm starting stops the preview and blocks previews`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        ringing.value = true
        runCurrent()

        assertNull(vm.uiState.value.previewing)
        assertTrue(vm.uiState.value.previewBlocked)
    }

    @Test
    fun `no preview starts while a real alarm rings`() = runTest {
        val vm = viewModel()
        runCurrent()
        ringing.value = true
        runCurrent()

        vm.onPreviewToggled(AlarmSound.SIREN)
        assertNull(vm.uiState.value.previewing)

        vm.onSoundSelected(AlarmSound.CHIME)
        assertNull(vm.uiState.value.previewing)
    }

    @Test
    fun `a sound can still be chosen while a real alarm rings`() = runTest {
        val vm = viewModel()
        runCurrent()
        ringing.value = true
        runCurrent()

        vm.onSoundSelected(AlarmSound.CHIME)

        assertEquals(AlarmSound.CHIME, sounds.choice)
        assertEquals(AlarmSound.CHIME, vm.uiState.value.selectedSound)
    }

    /** Read in the constructor: the very first state, before any coroutine has run. */
    @Test
    fun `a screen opened while an alarm rings starts blocked`() {
        ringing.value = true

        assertTrue(viewModel().uiState.value.previewBlocked)
    }

    /** The watch starts with the ViewModel, not on the first tap. */
    @Test
    fun `an alarm starting after the screen opened blocks previews with no tap`() = runTest {
        val vm = viewModel()
        runCurrent()
        assertFalse(vm.uiState.value.previewBlocked)

        ringing.value = true
        runCurrent()

        assertTrue(vm.uiState.value.previewBlocked)
    }

    @Test
    fun `previews are allowed again once the alarm stops`() = runTest {
        ringing.value = true
        val vm = viewModel()
        runCurrent()

        ringing.value = false
        runCurrent()
        vm.onPreviewToggled(AlarmSound.PULSE)

        assertFalse(vm.uiState.value.previewBlocked)
        assertEquals(AlarmSound.PULSE, vm.uiState.value.previewing)
    }

    // --- The player could not play ------------------------------------------------------

    @Test
    fun `a sound the phone cannot play clears the preview and says so`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)

        vm.onPreviewFailed(AlarmSound.SIREN)

        assertNull(vm.uiState.value.previewing)
        assertEquals(
            AlertNotificationsEvent.ShowMessage(AlertNotificationsViewModel.MSG_PREVIEW_FAILED),
            vm.events.first()
        )
    }

    @Test
    fun `a preview refused because an alarm got there first clears quietly`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.SIREN)
        // The alarm started between the tap and the player, before the
        // ViewModel heard of it.
        ringing.value = true

        vm.onPreviewFailed(AlarmSound.SIREN)
        runCurrent()

        assertNull(vm.uiState.value.previewing)
        vm.onScreenShown(notificationsAllowed = true)
        assertTrue(vm.uiState.value.previewBlocked)
    }

    @Test
    fun `a stale failure for another sound leaves the current preview alone`() = runTest {
        val vm = viewModel()
        runCurrent()
        vm.onPreviewToggled(AlarmSound.CHIME)

        vm.onPreviewFailed(AlarmSound.SIREN)

        assertEquals(AlarmSound.CHIME, vm.uiState.value.previewing)
    }
}
