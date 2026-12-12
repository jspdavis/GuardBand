package com.example.guardband.ui.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the process's [AlarmPlayer]s are doing, so a sound preview and a real
 * panic alarm never overlap: a real alarm stops every preview **before** it
 * starts, and no preview may start while a real alarm sounds. The alert
 * watch service, the Mock Sender's Test alarm and the Alert notifications
 * screen all run in the app's one process and share [shared].
 *
 * A preview only ever stops itself; nothing here lets a preview stop an
 * alarm. In memory only. Main thread only, like [AlarmPlayer].
 */
class AlarmPlayback {

    /** Something a real alarm can silence. */
    fun interface Preview {
        fun stopPreview()
    }

    private val alarms = mutableSetOf<Any>()
    private val previews = mutableSetOf<Preview>()

    private val _ringing = MutableStateFlow(false)

    /** A real alarm is sounding right now. */
    val ringing: StateFlow<Boolean> = _ringing.asStateFlow()

    /** A real alarm is about to start: every preview stops first. */
    fun alarmStarting(alarm: Any) {
        previews.toList().forEach { it.stopPreview() }
        previews.clear()
        alarms += alarm
        _ringing.value = true
    }

    /** That alarm stopped, or never managed to start. */
    fun alarmStopped(alarm: Any) {
        alarms -= alarm
        _ringing.value = alarms.isNotEmpty()
    }

    /** False while a real alarm sounds: a preview must not start then. */
    fun mayPreview(): Boolean = alarms.isEmpty()

    fun previewStarted(preview: Preview) {
        previews += preview
    }

    fun previewStopped(preview: Preview) {
        previews -= preview
    }

    companion object {
        /** The process's one instance. */
        val shared = AlarmPlayback()
    }
}
