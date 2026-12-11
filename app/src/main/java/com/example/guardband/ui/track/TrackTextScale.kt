package com.example.guardband.ui.track

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.view.ContextThemeWrapper
import com.example.guardband.R

/**
 * Track's text is 10% smaller than the rest of the app's (2026-12-12), so
 * names, places and chips fit the tab's pills and sheet without
 * overflowing.
 *
 * Done once, by inflating the tab through a context whose font scale is
 * [FACTOR] times the phone's ([wrap], used by
 * `TrackFragment.onGetLayoutInflater`). Every `sp` in Track's layouts, and
 * in the rows built later from that inflater or their parent's context
 * (alert rows, members, switcher rows, the layers sheet, the map's
 * bubbles), shrinks with it; the shared text styles stay as they are, so no
 * other screen changes. The phone's own font size still applies: this
 * multiplies it, it never replaces it.
 *
 * Two exceptions: the map credit is held at its own size (never under
 * 10 sp, docs/osmdroid.md §4.6, by [unscaledPx]), and text drawn in code
 * scales itself by [FACTOR].
 */
internal object TrackTextScale {

    /** Track's text size against the rest of the app. DESIGN: Jul */
    const val FACTOR = 0.9f

    /**
     * [base] with its font scale multiplied by [FACTOR]. The theme is
     * built anew on the scaled resources, because a theme resolves `sp`
     * with its own resources: [base]'s theme, then the app's theme
     * (`Theme.GuardBand`, the Home host's) applied over it, so Material's
     * views always find theirs. The configuration is [base]'s, dark mode
     * included, so colours and styles are unchanged.
     */
    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.fontScale = config.fontScale * FACTOR
        return ContextThemeWrapper(base, R.style.Theme_GuardBand).apply { applyOverrideConfiguration(config) }
    }

    /** A size inflated through [wrap], back at the size the app would give it. */
    fun unscaledPx(scaledPx: Float): Float = scaledPx / FACTOR
}
