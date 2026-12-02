package com.example.guardband.data.repository

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the user's active Track-tab Circle choice per phone.
 *
 * - `null`: not explicitly chosen yet (auto-select first available Circle if any,
 *   or Personal "My Band" mode if none).
 * - [PERSONAL_MODE_ID]: user explicitly chose Personal "My Band" mode.
 * - Any other non-blank string: explicit Circle ID.
 */
interface CircleSelectionStore {
    val selected: StateFlow<String?>
    fun select(circleIdOrPersonal: String?)

    companion object {
        const val PERSONAL_MODE_ID = "__personal__"
    }
}

fun CircleSelectionStore(prefs: SharedPreferences): CircleSelectionStore =
    SharedPreferencesCircleSelectionStore(prefs)

internal class SharedPreferencesCircleSelectionStore(
    private val prefs: SharedPreferences
) : CircleSelectionStore {

    private val _selected = MutableStateFlow(prefs.getString(KEY, null))
    override val selected: StateFlow<String?> = _selected.asStateFlow()

    override fun select(circleIdOrPersonal: String?) {
        prefs.edit().let {
            if (circleIdOrPersonal == null) it.remove(KEY) else it.putString(KEY, circleIdOrPersonal)
            it.apply()
        }
        _selected.value = circleIdOrPersonal
    }

    private companion object {
        const val KEY = "selected_circle_id"
    }
}
