package com.example.guardband.ui.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** One panic of one band. */
data class PanicKey(val bandId: String, val sequenceId: Long)

/**
 * What this phone did about a panic that the database cannot tell the alarm
 * yet (Batch C1): it **opened** the Incident view, or **acknowledged** it here
 * (the notification's action, or the app's button) before the write came
 * back. Either stops this phone's alarm at once ([PanicAlertDecider]).
 *
 * In memory, for this process only: nothing about a panic is stored on the
 * phone. After a restart the service rings only for panics it posts anew, so
 * a forgotten "opened" cannot bring an old alarm back.
 */
class PanicAlarmSignals {

    private val _opened = MutableStateFlow<Set<PanicKey>>(emptySet())
    val opened: StateFlow<Set<PanicKey>> = _opened.asStateFlow()

    private val _acknowledged = MutableStateFlow<Set<PanicKey>>(emptySet())
    val acknowledged: StateFlow<Set<PanicKey>> = _acknowledged.asStateFlow()

    fun markOpened(key: PanicKey) = _opened.update { it + key }

    fun markAcknowledged(key: PanicKey) = _acknowledged.update { it + key }

    /** Sign-out: another account on this phone starts with nothing. */
    fun clear() {
        _opened.value = emptySet()
        _acknowledged.value = emptySet()
    }

    companion object {
        /** The process's one instance: the service, the Acknowledge action and the Home host share it. */
        val shared = PanicAlarmSignals()
    }
}
