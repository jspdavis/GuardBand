package com.example.guardband.ui.track

/**
 * The Track switcher's motion (2026-12-15): the sheet drops [DROP_DP] into
 * place while it fades in, over [OPEN_MS]; it goes back up a little faster,
 * over [CLOSE_MS]. Track's dim and the host's dim over the bottom bar fade
 * with it, on the same timings, so the two read as one. Android's animator
 * duration scale applies (animations off means no motion at all). DESIGN: Jul
 */
internal object SwitcherMotion {

    /** How far above its place the sheet starts, in dp. */
    const val DROP_DP = 24f

    const val OPEN_MS = 220L

    const val CLOSE_MS = 160L
}
