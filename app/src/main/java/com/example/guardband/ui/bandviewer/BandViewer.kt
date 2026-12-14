package com.example.guardband.ui.bandviewer

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import com.example.guardband.R

/**
 * A view of the GuardBand band the user can turn. **The Device tab depends on
 * this and nothing else**: it does not know whether a real-time 3D model
 * ([ModelBandView]), turntable frames or a still image are behind it; [create]
 * decides. Onboarding's role step does not use it: it shows `art_band` itself.
 *
 * Purely visual: no data, no repository, no network, and nothing is stored.
 */
interface BandViewer {

    /** The view to put on screen. */
    val view: View

    /**
     * Whether the viewer is on screen and the app in the foreground. Only
     * while active may it animate or hold decoded images; inactive, it stops
     * every callback and lets its images go. The host calls this from its
     * own visibility (tab shown or hidden, resumed or paused).
     */
    fun setActive(active: Boolean)

    /** Frees everything for good. Call when the view is destroyed. */
    fun release()

    /** Resets rotation, zoom, and position back to the centered front-facing pose. */
    fun resetView() {}

    companion object {
        /**
         * The viewer for this build: the real-time `.glb` [ModelBandView] when
         * `guardband.glb` and Filament are available, falling back to [TurntableBandView].
         */
        fun create(
            context: Context,
            interactive: Boolean = true,
            zoomEnabled: Boolean = interactive
        ): BandViewer {
            if (ModelBandView.isAvailable(context)) {
                return ModelBandView(
                    context = context,
                    interactive = interactive,
                    zoomEnabled = zoomEnabled
                )
            }
            return TurntableBandView(
                context,
                AssetFrameSource(context.assets),
                checkNotNull(ContextCompat.getDrawable(context, R.drawable.art_band))
            )
        }
    }
}
