package com.example.guardband.testing

import com.example.guardband.data.repository.PendingInviteStore

/** In-memory [PendingInviteStore] with the real expiry rule. */
class FakePendingInviteStore(
    var code: String? = null,
    var savedAt: Long = 0L
) : PendingInviteStore {

    var clearCalls = 0; private set

    override fun save(code: String, savedAtMillis: Long) {
        this.code = code
        savedAt = savedAtMillis
    }

    override fun peek(nowMillis: Long): String? =
        code?.takeIf { PendingInviteStore.isFresh(savedAt, nowMillis) }

    override fun clear() {
        clearCalls++
        code = null
    }
}
