package com.example.guardband.data.repository

import com.example.guardband.data.model.PairedBand
import kotlinx.coroutines.flow.Flow

/**
 * The bands the signed-in account wears or watches: its own band, and the
 * band of each Circle it is in ([BandList]).
 *
 * Every screen that reads a band gets its id from here, through
 * [WatchedBandAlertRepository] and [BandSelection], never from a constant.
 * ViewModels never see a device id for reading (D4); the Device tab sees one
 * for display only.
 */
interface BandRepository {

    /** Every band this account wears or watches; empty when it has none. */
    fun observeBands(): Flow<List<PairedBand>>

    /**
     * Pairs [deviceId] to this account: the account becomes its one owner
     * (`devices/{id}/ownerUid`, write-once), wears it (`users/{uid}/band`,
     * replacing any band worn before) and becomes a wearer
     * (`users/{uid}/role`). Circles the account owns move to the new band,
     * with their guardians' read access and without the old invite code
     * (an invite names the band it was made for). The account's emergency
     * contacts are copied onto the band (`devices/{id}/contacts`, the same
     * selection as every contact write) and removed from the band it wore
     * before, in the same write.
     *
     * Fails with [BandError.AlreadyClaimed] when another account owns the
     * band, [BandError.NotAvailable] for an id that can never be paired (the
     * retired demo band, the account's own uid), or [BandError.NotSignedIn],
     * [BandError.PermissionDenied], [BandError.Network] (offline included:
     * the write times out rather than queueing).
     *
     * No proof yet that the account holds the band: the first account to
     * claim an id owns it (pairing stage 2, docs/device-pairing.md).
     * [deviceId] must already be checked by [BandIdInput].
     */
    suspend fun claimBand(deviceId: String): Result<Unit>

    /**
     * For Delete account, **before** the Auth user is deleted and while
     * `users/{uid}/band` is still there: removes the records about the
     * account's own band that live outside the band's tree. That is every
     * panic status (`incidentStatus/{band}`) and every read grant
     * (`deviceViewers/{band}`) left over after its Circles are gone.
     *
     * The band's own reports go later, in [wipeOwnBandReports]; its
     * `ownerUid` is write-once and stays (docs/circles.md, "Delete account").
     *
     * No band is a success. Safe to run again. Fails with the same
     * [BandError]s as [claimBand].
     */
    suspend fun removeOwnBandRecords(): Result<Unit>

    /**
     * For Delete account, **after** the deletion marker and before the Auth
     * user is deleted (2026-12-06): deletes the account's band's `latest`,
     * `history` (location history included) and `contacts` (2026-12-09), and
     * the `band` link the marker kept ([UserProfileRepository.markDeletionPending]), in one write. The
     * rules allow it only to the band's owner while `users/{uid}` carries the
     * marker (docs/database-rules.md §12). `ownerUid` stays.
     *
     * A band that keeps running writes new reports afterwards, which nobody
     * but the band can read. No band is a success. Safe to run again.
     */
    suspend fun wipeOwnBandReports(): Result<Unit>
}

/** Why a band write failed. Carries no message, like [AlertError]. */
sealed class BandError : Exception() {
    object NotSignedIn : BandError()
    object AlreadyClaimed : BandError()
    object NotAvailable : BandError()
    object PermissionDenied : BandError()
    object Network : BandError()

    /** Suppressed for the same reason as [ContactError.fillInStackTrace]. */
    override fun fillInStackTrace(): Throwable = this
}
