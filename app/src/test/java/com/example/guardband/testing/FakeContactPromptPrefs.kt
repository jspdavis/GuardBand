package com.example.guardband.testing

import com.example.guardband.ui.track.ContactPromptPrefs

/**
 * [ContactPromptPrefs] in memory: [dismissed] holds the account ids whose
 * Track contact prompt is dismissed. Shared by the Track tests and
 * onboarding's contacts step, which writes the same dismissal.
 */
class FakeContactPromptPrefs(val dismissed: MutableSet<String> = mutableSetOf()) : ContactPromptPrefs {
    override fun isDismissed(uid: String) = uid in dismissed
    override fun dismiss(uid: String) { dismissed += uid }
    override fun clear(uid: String) { dismissed -= uid }
}
