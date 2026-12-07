package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType

/**
 * What the signal stub over the map says (2026-12-07): the band's **latest
 * signal**, the newest check-in, panic, low-battery or unknown alert in the
 * history window the alert screens read. Tracking updates are never a signal.
 * It replaced the status card and the check-in pill.
 *
 * A tap on [Latest] puts that signal on the map (the band's face, its bubble
 * open; a panic's offers "View incident"); a tap on [NoBand] opens the join
 * step. The others do nothing.
 */
sealed interface TrackSignal {

    /** The shown band's alerts have not been read yet. */
    object Loading : TrackSignal

    /** No own band and no Circle guarded: nothing to show. */
    object NoBand : TrackSignal

    /** Read, and nothing but tracking updates in the window: "Nothing recent", not "never". */
    object None : TrackSignal

    /** The read failed with nothing to show. */
    object Unavailable : TrackSignal

    /**
     * The newest signal.
     *
     * @param elapsed recomputed on [TrackViewModel]'s ticker; null when the
     *   timestamp could not be read.
     */
    data class Latest(val alert: Alert, val elapsed: Elapsed?) : TrackSignal {
        /** Null for a type this build does not know ("Unknown alert"). */
        val type: AlertType? get() = alert.alertType()
    }
}
