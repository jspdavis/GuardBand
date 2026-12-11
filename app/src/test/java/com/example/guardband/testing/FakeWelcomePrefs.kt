package com.example.guardband.testing

import com.example.guardband.ui.welcome.WelcomePrefs

/** In-memory [WelcomePrefs], counting writes. */
class FakeWelcomePrefs(
    private var seen: Boolean = false
) : WelcomePrefs {

    var writes = 0
        private set

    override fun isSeen(): Boolean = seen

    override fun markSeen() {
        seen = true
        writes++
    }
}
