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

    /**
     * Short labels for several people at once, in the order given: each
     * one's first name, and "Ana C." for every name whose first name another
     * shares (case ignored), when the full name has a last word to take the
     * initial from. "" for a blank name: the screen words that itself.
     */
    fun shortLabels(fullNames: List<String?>): List<String> {
        val firsts = fullNames.map(::firstName)
        val counts = firsts.filter { it.isNotEmpty() }.groupingBy { it.lowercase() }.eachCount()
        return fullNames.mapIndexed { i, full ->
            val first = firsts[i]
            if (first.isEmpty() || (counts[first.lowercase()] ?: 0) < 2) return@mapIndexed first
            val words = full.orEmpty().trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (words.size < 2) first else "$first ${words.last().first().uppercaseChar()}."
        }
    }

    private val WHITESPACE = Regex("\\s+")
}
