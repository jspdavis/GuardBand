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
 *
 * **A display name wins (2026-12-12).** An account may choose a nickname
 * for its Circles (`DisplayNameWritePlan`); [shown] gives it in place of the
 * first name, verbatim, and the first name only while none is chosen. Every
 * screen that names another person goes through [shown] or the two-list
 * [shortLabels]; the full name is shown only to its own account.
 */
object PersonNames {

    /** The first word of [fullName], trimmed; "" when there is none. */
    fun firstName(fullName: String?): String =
        fullName?.trim()?.split(WHITESPACE)?.firstOrNull { it.isNotEmpty() }.orEmpty()

    /**
     * How a person is shown to others: their chosen [displayName], trimmed,
     * or else the first word of [fullName]; "" when neither has anything.
     */
    fun shown(displayName: String?, fullName: String?): String =
        displayName?.trim()?.takeIf { it.isNotEmpty() } ?: firstName(fullName)

    /**
     * Short labels for several people at once, in the order given: each
     * one's first name, and "Ana C." for every name whose first name another
     * shares (case ignored), when the full name has a last word to take the
     * initial from. "" for a blank name: the screen words that itself.
     */
    fun shortLabels(fullNames: List<String?>): List<String> =
        shortLabels(fullNames, List(fullNames.size) { null })

    /**
     * [shortLabels] for people who may have chosen a display name
     * ([displayNames], index for index with [fullNames]; null for none).
     * Each is labelled as [shown] says. A chosen display name is kept as
     * chosen, even when another label matches it; only a first name that
     * another label matches gets "Ana C.", so two Anas can still be told apart.
     */
    fun shortLabels(fullNames: List<String?>, displayNames: List<String?>): List<String> {
        require(fullNames.size == displayNames.size) { "One display name per full name" }
        val labels = fullNames.indices.map { shown(displayNames[it], fullNames[it]) }
        val counts = labels.filter { it.isNotEmpty() }.groupingBy { it.lowercase() }.eachCount()
        return fullNames.mapIndexed { i, full ->
            val label = labels[i]
            val chosen = !displayNames[i].isNullOrBlank()
            if (chosen || label.isEmpty() || (counts[label.lowercase()] ?: 0) < 2) return@mapIndexed label
            val words = full.orEmpty().trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (words.size < 2) label else "$label ${words.last().first().uppercaseChar()}."
        }
    }

    private val WHITESPACE = Regex("\\s+")
}
