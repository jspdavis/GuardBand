package com.example.guardband.testing

import com.example.guardband.ui.notifications.PrimaryPromptStore

/** In-memory [PrimaryPromptStore]: what each account has seen, nothing on disk. */
class FakePrimaryPromptStore : PrimaryPromptStore {

    val byUid = mutableMapOf<String, Set<String>>()

    override fun seen(uid: String): Set<String> = byUid[uid].orEmpty()

    override fun setSeen(uid: String, circleIds: Set<String>) {
        byUid[uid] = circleIds.toSet()
    }
}
