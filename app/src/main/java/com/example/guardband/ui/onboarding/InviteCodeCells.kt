package com.example.guardband.ui.onboarding

import com.example.guardband.data.repository.InviteCode

/**
 * What the join step's eight code boxes show (Stitch join_as_guardian,
 * 2026-12-12): one character per box, the hyphen left out (it sits between
 * the two groups of four on its own), and which box is current.
 *
 * Pure, so the mapping is unit-tested; [InviteCodeField] draws it.
 *
 * @property chars [InviteCode.LENGTH] entries, null where nothing is typed yet.
 * @property current The box the next character goes in (the last box once
 *   all are full), or -1 while the field does not have focus.
 */
data class InviteCodeCells(val chars: List<Char?>, val current: Int) {

    companion object {
        /** [text] as the join field holds it (`ABCD`, `ABCD-EF`; [InviteCode.asTyped]). */
        fun of(text: String, focused: Boolean): InviteCodeCells {
            val typed = text.filter { it != '-' }.take(InviteCode.LENGTH)
            val chars = List(InviteCode.LENGTH) { typed.getOrNull(it) }
            val current = if (focused) minOf(typed.length, InviteCode.LENGTH - 1) else -1
            return InviteCodeCells(chars, current)
        }
    }
}
