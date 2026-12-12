package com.example.guardband.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Alert notifications (opened from its row in Settings): the opt-in switch
 * for the alert watch ([AlertWatchService]). It was a switch on the Settings
 * list itself until 2026-10-20.
 *
 * Off by default. Turning it on asks for the notification permission first
 * where the phone has one (API 33+), from the tap, never at launch; a
 * refusal leaves it off and offers the system page. Whether the phone allows
 * notifications is the Activity's to read (it needs a Context), so it is
 * passed in with each call.
 *
 * **The panic alarm sound** (2026-12-12): which sound a primary guardian's
 * panic alarm loops ([AlarmPlayer]), saved on this phone ([AlarmSoundPrefs])
 * and shown to everyone, since anyone can be made a primary guardian. A row
 * tap selects the sound and previews it; the play button previews without
 * selecting, and stops a preview playing. A preview lasts [previewMs] and
 * is state ([AlertNotificationsUiState.previewing]), never an event, so a
 * hidden screen can never start one later. It stops when the screen is
 * hidden ([onScreenHidden]) and when a real alarm starts ([alarmRinging]),
 * and none starts while one rings.
 */
class AlertNotificationsViewModel(
    private val alertPrefs: AlertNotificationPrefs,
    private val alarmSounds: AlarmSoundPrefs,
    private val alarmRinging: StateFlow<Boolean>,
    private val previewMs: Long = PREVIEW_MS
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AlertNotificationsUiState(
            selectedSound = alarmSounds.choice,
            previewBlocked = alarmRinging.value
        )
    )
    val uiState: StateFlow<AlertNotificationsUiState> = _uiState.asStateFlow()

    private val _events = Channel<AlertNotificationsEvent>(Channel.BUFFERED)
    val events: Flow<AlertNotificationsEvent> = _events.receiveAsFlow()

    /** The prompt was refused this time the screen was open. */
    private var refused = false

    /** Ends the preview after [previewMs]. */
    private var previewTimer: Job? = null

    init {
        viewModelScope.launch {
            alarmRinging.collect { ringing ->
                if (ringing) clearPreview()
                _uiState.update { it.copy(previewBlocked = ringing) }
            }
        }
    }

    /**
     * The screen came to the front. Notifications may have been turned on or
     * off in system settings meanwhile.
     */
    fun onScreenShown(notificationsAllowed: Boolean) {
        render(notificationsAllowed)
    }

    /**
     * The switch was flipped.
     *
     * @param notificationsAllowed the phone lets the app post right now.
     * @param canAskPermission the system prompt can be shown (API 33+, not
     *   granted). False below API 33, where blocked means blocked in settings.
     */
    fun onAlertNotificationsToggled(on: Boolean, notificationsAllowed: Boolean, canAskPermission: Boolean) {
        when {
            !on -> {
                alertPrefs.watchEnabled = false
                _events.trySend(AlertNotificationsEvent.StopAlertWatch)
                render(notificationsAllowed)
            }
            notificationsAllowed -> enableWatch()
            canAskPermission -> {
                // Stays off until the answer comes back. Marked for the
                // hard-block check (AlertPermission), as setup's offer does.
                render(notificationsAllowed)
                alertPrefs.permissionRequested = true
                _events.trySend(AlertNotificationsEvent.RequestNotificationPermission)
            }
            else -> {
                refused = true
                render(notificationsAllowed = false)
            }
        }
    }

    /** The system prompt's answer. */
    fun onNotificationPermissionResult(granted: Boolean) {
        if (granted) {
            enableWatch()
        } else {
            refused = true
            render(notificationsAllowed = false)
        }
    }

    /** "Open notification settings", under a blocked switch. */
    fun onOpenNotificationSettingsClicked() {
        _events.trySend(AlertNotificationsEvent.OpenNotificationSettings)
    }

    /** "Keep watching while the phone sleeps". */
    fun onBatterySettingsClicked() {
        _events.trySend(AlertNotificationsEvent.OpenBatterySettings)
    }

    /** A system settings page this phone does not have. */
    fun onSystemSettingsUnavailable() {
        _events.trySend(AlertNotificationsEvent.ShowMessage(MSG_NO_SYSTEM_SETTINGS))
    }

    /** A sound's row: it becomes the panic alarm sound, and plays. */
    fun onSoundSelected(sound: AlarmSound) {
        if (alarmSounds.choice != sound) alarmSounds.choice = sound
        _uiState.update { it.copy(selectedSound = sound) }
        startPreview(sound)
    }

    /** A sound's play/stop button: previews it, or stops it; the choice stays. */
    fun onPreviewToggled(sound: AlarmSound) {
        if (_uiState.value.previewing == sound) clearPreview() else startPreview(sound)
    }

    /**
     * The screen's player could not play [sound]: a real alarm got there
     * first, or the phone could play nothing. Says so only in the second case.
     */
    fun onPreviewFailed(sound: AlarmSound) {
        if (_uiState.value.previewing != sound) return
        clearPreview()
        if (!alarmRinging.value) _events.trySend(AlertNotificationsEvent.ShowMessage(MSG_PREVIEW_FAILED))
    }

    /** The screen left the foreground (another screen, the home button, a rotation): silence. */
    fun onScreenHidden() {
        clearPreview()
    }

    private fun startPreview(sound: AlarmSound) {
        if (alarmRinging.value) return
        previewTimer?.cancel()
        _uiState.update { it.copy(previewing = sound) }
        previewTimer = viewModelScope.launch {
            delay(previewMs)
            _uiState.update { it.copy(previewing = null) }
        }
    }

    private fun clearPreview() {
        previewTimer?.cancel()
        previewTimer = null
        _uiState.update { it.copy(previewing = null) }
    }

    private fun enableWatch() {
        alertPrefs.watchEnabled = true
        refused = false
        _events.trySend(AlertNotificationsEvent.StartAlertWatch)
        render(notificationsAllowed = true)
    }

    private fun render(notificationsAllowed: Boolean) {
        val wanted = alertPrefs.watchEnabled
        _uiState.update {
            it.copy(
                alertNotificationsOn = wanted && notificationsAllowed,
                notificationsBlocked = !notificationsAllowed && (wanted || refused)
            )
        }
    }

    companion object {
        const val MSG_NO_SYSTEM_SETTINGS =
            "This phone has no settings page for that. Look under Apps → GuardBand."
        const val MSG_PREVIEW_FAILED = "This phone could not play that sound."

        /** How long a preview plays before it stops by itself. */
        const val PREVIEW_MS = 4_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                AlertNotificationsViewModel(
                    AlertNotificationPrefs.from(app),
                    AlarmSoundPrefs.from(app),
                    AlarmPlayback.shared.ringing
                )
            }
        }
    }
}
