package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import com.example.guardband.ui.track.TrackView
import com.example.guardband.ui.track.TrackViews

/**
 * One band the alert watch listens to, and the Circle it is watched through.
 *
 * @param circleName the guarded Circle's name, which goes in the **private**
 *   notification only (never its public, lock-screen version); null for the
 *   account's own band.
 */
data class AlertWatchTarget(val deviceId: String, val circleName: String?)

/**
 * Which bands the watch follows (2026-12-06): the account's own band, and the
 * band of every Circle it guards, the same list Track offers ([TrackViews]),
 * so a guardian is told about every wearer they could open. Pure, so it is a
 * plain JVM test. It ignores Track's switcher: what is on screen is not what
 * one must be told about.
 */
object AlertWatchTargets {

    fun of(ownBand: String?, circles: List<Circle>, myUid: String?): List<AlertWatchTarget> =
        TrackViews.of(ownBand, circles, myUid)
            .map { view ->
                when (view) {
                    is TrackView.Own -> AlertWatchTarget(view.bandId, circleName = null)
                    is TrackView.Guarding -> AlertWatchTarget(view.bandId, view.circle.name.ifBlank { null })
                }
            }
            // A band reachable two ways is one listener: the own band, else
            // the first Circle that shows it.
            .distinctBy { it.deviceId }
}
