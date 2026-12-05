package com.example.guardband.ui.account

import com.example.guardband.data.model.SignInProvider

/**
 * What Account information's Password section shows. Pure, so the rule is a
 * plain JVM test.
 *
 * - **A Google account** gets an empty state: its password is Google's, set
 *   in the Google account, and there is nothing here to change.
 * - **Any account with a password** (mixed ones too) has no section. Change
 *   password went with Google-only sign-in (2026-12-05), and telling a
 *   password account its password is Google's would be false.
 * - **An account with neither** has no section either: there is nothing to
 *   offer and nothing true to say about it.
 */
enum class PasswordOption {
    MANAGED_BY_GOOGLE,
    NONE;

    companion object {
        fun of(providers: Set<SignInProvider>): PasswordOption = when {
            SignInProvider.PASSWORD in providers -> NONE
            SignInProvider.GOOGLE in providers -> MANAGED_BY_GOOGLE
            else -> NONE
        }
    }
}
