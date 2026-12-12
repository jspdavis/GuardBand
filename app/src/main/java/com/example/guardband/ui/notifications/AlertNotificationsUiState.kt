package com.example.guardband.ui.notifications

/**
 * The Alert notifications screen's state: its switch, and the panic alarm
 * sound picker.
 *
 * @param alertNotificationsOn the switch, and whether the battery row shows.
 *   On only while the user wants it **and** the phone lets the app post: a
 *   switch reading "on" over a blocked app would be a lie.
 * @param notificationsBlocked the phone refuses GuardBand's notifications
 *   (the prompt was refused, or they were turned off in system settings), so
 *   the help text says so and offers the system page.
 * @param alarmSounds the picker's rows, in order.
 * @param selectedSound the saved panic alarm sound, the checked row.
 * @param previewing the sound being previewed, or null. The screen's preview
 *   player follows this and nothing else, so a preview can only play while
 *   the state says so.
 * @param previewBlocked a real panic alarm is ringing: no preview may play,
 *   and the play buttons are disabled.
 */
data class AlertNotificationsUiState(
    val alertNotificationsOn: Boolean = false,
    val notificationsBlocked: Boolean = false,
    val alarmSounds: List<AlarmSound> = AlarmSound.entries,
    val selectedSound: AlarmSound = AlarmSound.DEFAULT,
    val previewing: AlarmSound? = null,
    val previewBlocked: Boolean = false
)
