package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import com.example.guardband.ui.track.TrackView
import com.example.guardband.ui.track.TrackViews
import com.example.guardband.utils.PersonNames

/**
 * One band the alert watch listens to, and whose it is.
 *
 * @param guarded whether it is another wearer's band, watched through their
 *   Circle (false for the account's own band).
 * @param wearerName that wearer's first name (2026-12-10, notice 1.6: a
 *   Circle has no name of its own any more), which goes in the **private**
 *   notification only, never its public, lock-screen version; null for the
 *   own band, or when the wearer's member record holds no name.
 */
data class AlertWatchTarget(
    val deviceId: String,
    val wearerName: String?,
    val guarded: Boolean = wearerName != null
)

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
                    is TrackView.Own -> AlertWatchTarget(view.bandId, wearerName = null, guarded = false)
                    is TrackView.Guarding -> AlertWatchTarget(
                        view.bandId,
                        wearerName = PersonNames.firstName(view.circle.ownerName).ifEmpty { null },
                        guarded = true
                    )
                }
            }
            // A band reachable two ways is one listener: the own band, else
            // the first Circle that shows it.
            .distinctBy { it.deviceId }
}
