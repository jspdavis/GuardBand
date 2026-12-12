package com.example.guardband.testing

import com.example.guardband.ui.home.PanicNavStore
import com.example.guardband.ui.notifications.PanicKey

/** In-memory [PanicNavStore]: each account's handled panics, nothing on disk. */
class FakePanicNavStore : PanicNavStore {

    val byUid = mutableMapOf<String, MutableSet<PanicKey>>()

    override fun isHandled(uid: String, key: PanicKey): Boolean = byUid[uid]?.contains(key) == true

    override fun markHandled(uid: String, key: PanicKey) {
        byUid.getOrPut(uid) { mutableSetOf() } += key
    }
}
