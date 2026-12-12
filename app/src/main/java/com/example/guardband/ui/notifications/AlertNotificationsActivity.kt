package com.example.guardband.ui.notifications

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import kotlinx.coroutines.launch

/**
 * Alert notifications: the switch that starts and stops the alert watch,
 * opened from its row in Settings (and from the watch's own ongoing
 * notification, through the Home gate and Settings).
 *
 * This Activity owns what needs a Context: whether the phone allows the
 * app's notifications, the permission prompt, starting and stopping the
 * watch, and the two system pages. The switch is re-read every time the
 * screen comes to the front, since notifications can be turned off in system
 * settings.
 *
 * An Activity rather than a Fragment pushed over the Home host, for the
 * reason Account information and Changelog are: the host's Back always
 * returns to a tab, and Back from here has to return to Settings. It sits
 * outside the host's gates like those two; it shows nothing about the user
 * or the band, and the watch it starts checks the session itself
 * ([AlertWatch.shouldRun]).
 *
 * **The panic alarm sound picker** (2026-12-12): one `item_alarm_sound` row
 * per [AlarmSound]. The screen owns the preview player ([AlarmPlayer] in
 * preview mode) because it needs a Context, and the player only ever
 * follows [AlertNotificationsUiState.previewing]. `onStop` (another screen,
 * the home button, a rotation) silences it at once and tells the ViewModel;
 * `onDestroy` releases it. A real alarm stops it on its own ([AlarmPlayback]).
 *
 * View ids: ib_alert_notifications_back, tv_alert_notifications_title,
 * sw_alert_notifications, tv_alert_notifications_help,
 * btn_alert_notifications_system_settings, ll_alert_notifications_battery,
 * tv_alert_notifications_battery, tv_alert_notifications_sound_title,
 * tv_alert_notifications_sound_help, tv_alert_notifications_sound_ringing,
 * ll_alert_notifications_sounds; per row (item_alarm_sound): rb_alarm_sound,
 * ib_alarm_sound_preview.
 *
 * Flow: Settings → AlertNotificationsActivity → (Back) Settings
 */
class AlertNotificationsActivity : AppCompatActivity() {

    private val viewModel: AlertNotificationsViewModel by viewModels { AlertNotificationsViewModel.Factory }

    private val askNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onNotificationPermissionResult(granted)
        }

    private lateinit var alertSwitch: MaterialSwitch
    private lateinit var alertHelp: TextView
    private lateinit var notificationSettingsButton: Button
    private lateinit var batterySection: View
    private lateinit var soundRinging: View

    /** One row per sound, in the picker's order. */
    private val soundRows = mutableMapOf<AlarmSound, SoundRow>()

    private class SoundRow(val radio: MaterialRadioButton, val preview: ImageButton)

    private val previewPlayer by lazy { AlarmPlayer(this, AlarmPlayer.Mode.PREVIEW) }

    /** What the preview player was last told to play; it follows the state's `previewing`. */
    private var playingPreview: AlarmSound? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alert_notifications)

        findViewById<ImageButton>(R.id.ib_alert_notifications_back).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        alertSwitch = findViewById(R.id.sw_alert_notifications)
        alertHelp = findViewById(R.id.tv_alert_notifications_help)
        notificationSettingsButton = findViewById(R.id.btn_alert_notifications_system_settings)
        batterySection = findViewById(R.id.ll_alert_notifications_battery)
        soundRinging = findViewById(R.id.tv_alert_notifications_sound_ringing)
        buildSoundRows(viewModel.uiState.value.alarmSounds)

        // A click, not a checked-change listener: render() sets isChecked
        // too, and that must not count as the user flipping it. The tap has
        // already moved the switch, so render the decided state at once: a
        // state that did not change (still off, waiting for the prompt) emits
        // nothing and would leave it showing "on".
        alertSwitch.setOnClickListener {
            viewModel.onAlertNotificationsToggled(
                on = alertSwitch.isChecked,
                notificationsAllowed = notificationsAllowed(),
                canAskPermission = canAskPermission()
            )
            render(viewModel.uiState.value)
        }
        notificationSettingsButton.setOnClickListener { viewModel.onOpenNotificationSettingsClicked() }
        findViewById<TextView>(R.id.tv_alert_notifications_battery)
            .setOnClickListener { viewModel.onBatterySettingsClicked() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenShown(notificationsAllowed())
    }

    /**
     * Leaving, backgrounding or rotating: silence now, not when the state
     * catches up (collection has already stopped by the time it would).
     */
    override fun onStop() {
        stopPreviewPlayer()
        viewModel.onScreenHidden()
        super.onStop()
    }

    override fun onDestroy() {
        stopPreviewPlayer()
        super.onDestroy()
    }

    private fun buildSoundRows(sounds: List<AlarmSound>) {
        val container = findViewById<LinearLayout>(R.id.ll_alert_notifications_sounds)
        sounds.forEach { sound ->
            val row = layoutInflater.inflate(R.layout.item_alarm_sound, container, false)
            val radio = row.findViewById<MaterialRadioButton>(R.id.rb_alarm_sound)
            val preview = row.findViewById<ImageButton>(R.id.ib_alarm_sound_preview)
            radio.setText(sound.labelRes)
            // A tap has already checked the box: render the decided state at
            // once, as the switch does.
            radio.setOnClickListener {
                viewModel.onSoundSelected(sound)
                render(viewModel.uiState.value)
            }
            preview.setOnClickListener { viewModel.onPreviewToggled(sound) }
            container.addView(row)
            soundRows[sound] = SoundRow(radio, preview)
        }
    }

    private fun render(state: AlertNotificationsUiState) {
        alertSwitch.isChecked = state.alertNotificationsOn
        alertHelp.setText(
            if (state.notificationsBlocked) R.string.label_settings_alert_notifications_blocked
            else R.string.label_settings_alert_notifications_help
        )
        notificationSettingsButton.isVisible = state.notificationsBlocked
        batterySection.isVisible = state.alertNotificationsOn
        renderSounds(state)
        syncPreviewPlayer(state.previewing)
    }

    private fun renderSounds(state: AlertNotificationsUiState) {
        soundRinging.isVisible = state.previewBlocked
        soundRows.forEach { (sound, row) ->
            row.radio.isChecked = sound == state.selectedSound
            val playing = sound == state.previewing
            val label = getString(sound.labelRes)
            row.preview.setImageResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play_arrow)
            row.preview.contentDescription = getString(
                if (playing) R.string.cd_alarm_sound_stop else R.string.cd_alarm_sound_play,
                label
            )
            row.preview.isEnabled = !state.previewBlocked
            row.preview.alpha = if (state.previewBlocked) DISABLED_ALPHA else 1f
        }
    }

    /** The preview player plays what the state says, and only that. */
    private fun syncPreviewPlayer(previewing: AlarmSound?) {
        if (previewing == playingPreview) return
        playingPreview = previewing
        if (previewing == null) {
            previewPlayer.stop()
        } else if (!previewPlayer.preview(previewing)) {
            playingPreview = null
            viewModel.onPreviewFailed(previewing)
        }
    }

    private fun stopPreviewPlayer() {
        playingPreview = null
        previewPlayer.stop()
    }

    private fun handleEvent(event: AlertNotificationsEvent) {
        when (event) {
            is AlertNotificationsEvent.ShowMessage ->
                Toast.makeText(this, event.text, Toast.LENGTH_SHORT).show()

            AlertNotificationsEvent.RequestNotificationPermission ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    askNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }

            AlertNotificationsEvent.StartAlertWatch -> AlertWatch.start(this)

            AlertNotificationsEvent.StopAlertWatch -> AlertWatch.stop(this)

            AlertNotificationsEvent.OpenNotificationSettings -> openSystemPage(notificationSettingsIntent())

            AlertNotificationsEvent.OpenBatterySettings ->
                openSystemPage(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun notificationsAllowed(): Boolean = AlertWatch.notificationsAllowed(this)

    private fun canAskPermission(): Boolean = AlertWatch.canAskPermission(this)

    private fun notificationSettingsIntent(): Intent = AlertWatch.notificationSettingsIntent(this)

    private fun openSystemPage(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            viewModel.onSystemSettingsUnavailable()
        }
    }

    private companion object {
        /** A play button while a real alarm rings: visibly off. */
        const val DISABLED_ALPHA = 0.38f
    }
}
