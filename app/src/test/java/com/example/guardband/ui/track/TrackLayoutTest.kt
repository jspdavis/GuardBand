package com.example.guardband.ui.track

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.view.ContextThemeWrapper
import androidx.coordinatorlayout.widget.CoordinatorLayout
import com.example.guardband.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Track's layout keeps the switcher overlay out of the CoordinatorLayout
 * that holds the bottom sheet (2026-12-12). Inside it, the sheet could not
 * be dragged once the switcher had been opened: the sheet's ViewDragHelper
 * picks the topmost child under the finger by bounds alone, and a gone
 * overlay keeps the full-screen bounds of its last layout.
 */
@RunWith(RobolectricTestRunner::class)
class TrackLayoutTest {

    private fun themed() = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_GuardBand)

    private fun inflate(scaled: Boolean = false): View {
        val context = if (scaled) TrackTextScale.wrap(themed()) else themed()
        return LayoutInflater.from(context).inflate(R.layout.fragment_track, null, false)
    }

    @Test
    fun `the bottom sheet is a child of the CoordinatorLayout`() {
        val root = inflate()
        val coordinator = root.findViewById<CoordinatorLayout>(R.id.track_root)
        val sheet = root.findViewById<View>(R.id.track_recent_alerts_panel)
        assertSame(coordinator, sheet.parent)
        assertNotNull(BottomSheetBehavior.from(sheet))
    }

    @Test
    fun `the switcher overlay is outside the CoordinatorLayout, above it`() {
        val root = inflate()
        val coordinator = root.findViewById<CoordinatorLayout>(R.id.track_root)
        val switcher = root.findViewById<View>(R.id.fl_track_switcher)
        val ancestors = generateSequence(switcher.parent as? View) { it.parent as? View }.toList()
        assertTrue("the switcher must not sit inside track_root", ancestors.none { it === coordinator })
        val parent = switcher.parent as ViewGroup
        assertSame(coordinator.parent, parent)
        assertTrue(
            "the switcher must be drawn after the CoordinatorLayout",
            parent.indexOfChild(switcher) > parent.indexOfChild(coordinator)
        )
    }

    // ── Track's text, 10% smaller (2026-12-12) ───────────────────────────────

    @Test
    fun `the scaled context inflates every Track text at 90 percent`() {
        val plain = inflate()
        val scaled = inflate(scaled = true)
        for (id in listOf(R.id.tv_wearer_name, R.id.tv_track_checkin_label, R.id.tv_track_profile_name)) {
            val normal = plain.findViewById<TextView>(id).textSize
            val small = scaled.findViewById<TextView>(id).textSize
            assertEquals(normal * TrackTextScale.FACTOR, small, 0.5f)
        }
    }

    @Test
    fun `the scaled context keeps the theme's colours`() {
        val plain = inflate().findViewById<TextView>(R.id.tv_wearer_name)
        val scaled = inflate(scaled = true).findViewById<TextView>(R.id.tv_wearer_name)
        assertEquals(plain.currentTextColor, scaled.currentTextColor)
    }

    @Test
    fun `undoing the scale gives the size the app would give`() {
        val plain = inflate().findViewById<TextView>(R.id.track_map_attribution).textSize
        val scaled = inflate(scaled = true).findViewById<TextView>(R.id.track_map_attribution).textSize
        assertEquals(plain, TrackTextScale.unscaledPx(scaled), 0.5f)
    }
}
