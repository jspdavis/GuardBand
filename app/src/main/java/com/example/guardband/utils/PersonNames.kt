package com.example.guardband.utils

/**
 * How the app shows a person by name where a Circle used to show its own
 * name (2026-12-10): a Circle has no name, so a guardian sees the wearer's
 * first name ("Ana"), and the wearer's own Circle is "Ana's circle". Pure,
 * so it is a plain JVM test.
 *
 * The names come from the member records each account writes for itself
 * (its Google display name), so they can be anything: blank, one word, or
 * several. Nothing here logs.
 */
object PersonNames {

    /** The first word of [fullName], trimmed; "" when there is none. */
    fun firstName(fullName: String?): String =
        fullName?.trim()?.split(WHITESPACE)?.firstOrNull { it.isNotEmpty() }.orEmpty()

    private val WHITESPACE = Regex("\\s+")
}
