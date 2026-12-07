package com.example.guardband.data.repository

import com.example.guardband.data.model.BandRelation
import com.example.guardband.data.model.PairedBand

/**
 * The account's band list, from what [FirebaseBandRepository] read. **The one
 * place that decides it**, pure so it is a plain JVM test (`BandListTest`).
 *
 * - **Worn:** the band the account paired (`users/{uid}/band`), if any.
 * - **Watched:** the band of every Circle the account is in
 *   (`circles/{c}/bandId`). Circles are the only way to watch a band.
 *
 * **No fallback.** Until 2026-12-06 an account with no band wore the shared
 * demo band, `guardband-001`; that band is retired (its reads and writes are
 * closed), so an account with no band and no Circle has no bands at all, and
 * the screens say so.
 *
 * A band is listed once; worn wins over watched (a wearer's own Circles all
 * carry its own band).
 */
internal object BandList {

    /**
     * @param ownBand the account's own band, or null.
     * @param circleBands the band of each Circle the account is in, in any
     *   order, repeats allowed.
     */
    fun of(ownBand: String?, circleBands: List<String>): List<PairedBand> {
        val worn = listOfNotNull(ownBand).map { PairedBand(it, BandRelation.WEARER) }
        val watched = circleBands.distinct()
            .filterNot { it == ownBand }
            .map { PairedBand(it, BandRelation.WATCHER) }
        return worn + watched
    }
}
