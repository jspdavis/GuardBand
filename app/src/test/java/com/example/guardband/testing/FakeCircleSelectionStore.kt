package com.example.guardband.testing

import com.example.guardband.data.repository.CircleSelectionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeCircleSelectionStore(initial: String? = null) : CircleSelectionStore {
    private val _selected = MutableStateFlow(initial)
    override val selected: StateFlow<String?> = _selected.asStateFlow()

    override fun select(circleIdOrPersonal: String?) {
        _selected.value = circleIdOrPersonal
    }
}
