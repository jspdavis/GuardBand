package com.example.guardband.ui.contacts

/**
 * The contact editor's First and Last name fields (Stitch mockup, 2026-12-11)
 * over the one stored `name`, and a row's initials. Pure, so it is tested.
 *
 * Nothing about storage changes: the two fields are joined with one space
 * into the `name` the editor has always handed back, and an existing name is
 * split at its first space to fill them, so "Maria de la Cruz" edits as
 * "Maria" and "de la Cruz" and saves back unchanged.
 */
object ContactNames {

    private val SPACES = Regex("\\s+")

    /** First and last name of [name]: split at the first run of spaces. */
    fun split(name: String): Pair<String, String> {
        val trimmed = name.trim()
        val match = SPACES.find(trimmed) ?: return trimmed to ""
        return trimmed.substring(0, match.range.first) to trimmed.substring(match.range.last + 1)
    }

    /** The stored name for the two fields: each trimmed, joined by one space. */
    fun join(first: String, last: String): String =
        listOf(first.trim(), last.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    /**
     * A row's avatar letters: the first letter of the first and last words,
     * or of the only one, upper-cased. Empty for a blank name.
     */
    fun initials(name: String): String {
        val words = name.trim().split(SPACES).filter { it.isNotEmpty() }
        if (words.isEmpty()) return ""
        val letters = if (words.size == 1) {
            firstLetter(words.first())
        } else {
            firstLetter(words.first()) + firstLetter(words.last())
        }
        return letters.uppercase()
    }

    /** The first whole character, so a surrogate pair is never cut in half. */
    private fun firstLetter(word: String): String =
        word.substring(0, Character.charCount(word.codePointAt(0)))
}
