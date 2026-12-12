package com.example.guardband.ui.track

import com.example.guardband.data.model.Circle
import com.example.guardband.data.repository.CircleSelectionStore
import com.example.guardband.utils.PersonNames

/**
 * One thing Track can show: always **one band** (docs/circles.md).
 *
 * - [Own]: the account's own band. Its members list is the Circle the
 *   account owns for it, if any ([TrackViews.ownedCircleOf]).
 * - [Guarding]: a Circle the account is a guardian in, which shows that
 *   Circle's wearer's band.
 */
sealed interface TrackView {
    val bandId: String

    /** What [CircleSelectionStore] keeps for this view. */
    val key: String

    data class Own(override val bandId: String) : TrackView {
        override val key: String get() = CircleSelectionStore.PERSONAL_MODE_ID
    }

    data class Guarding(val circle: Circle) : TrackView {
        override val bandId: String get() = checkNotNull(circle.bandId)
        override val key: String get() = circle.id
    }
}

/**
 * Which views Track offers and which one it opens on. **The one place that
 * decides it**, pure so it is a plain JVM test.
 */
object TrackViews {

    /**
     * The account's own band first (if it wears one), then every Circle it
     * guards, in the order given. A Circle the account owns is not a view of
     * its own: it shows the same band as [TrackView.Own]. A Circle with no
     * band is skipped, since there is nothing to show.
     */
    fun of(ownBand: String?, circles: List<Circle>, myUid: String?): List<TrackView> {
        val own = listOfNotNull(ownBand?.let { TrackView.Own(it) })
        val guarding = circles
            .filter { it.ownerUid != myUid && !it.bandId.isNullOrEmpty() }
            .distinctBy { it.id }
            .map { TrackView.Guarding(it) }
        return own + guarding
    }

    /**
     * The view to open: the stored choice while it is still offered, else the
     * own band, else the first Circle guarded, else none.
     */
    fun choose(views: List<TrackView>, storedKey: String?): TrackView? =
        views.firstOrNull { it.key == storedKey }
            ?: views.firstOrNull { it is TrackView.Own }
            ?: views.firstOrNull()

    /**
     * The switcher's label for each guarded band, by view key (2026-12-10):
     * its wearer's display name, else their first name, with a last initial
     * where two first names match ([PersonNames.shortLabels]); "" when the
     * wearer has no stored name.
     */
    fun labelsOf(views: List<TrackView>): Map<String, String> {
        val guarding = views.filterIsInstance<TrackView.Guarding>()
        return guarding.map { it.key }.zip(PersonNames.shortLabels(
            guarding.map { it.circle.ownerName },
            guarding.map { it.circle.ownerNickname }
        )).toMap()
    }

    /** The Circle the account owns, whose members the own view lists; null when it owns none. */
    fun ownedCircleOf(circles: List<Circle>, myUid: String?): Circle? =
        ownedCirclesOf(circles, myUid).firstOrNull()

    /**
     * Every Circle the account owns, in the order given. Several may share
     * the one band: each is a separate group of guardians.
     */
    fun ownedCirclesOf(circles: List<Circle>, myUid: String?): List<Circle> =
        if (myUid == null) emptyList() else circles.filter { it.ownerUid == myUid }.distinctBy { it.id }
}
