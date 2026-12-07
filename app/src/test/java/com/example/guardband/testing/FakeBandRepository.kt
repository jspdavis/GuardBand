package com.example.guardband.testing

import com.example.guardband.data.model.BandRelation
import com.example.guardband.data.model.PairedBand
import com.example.guardband.data.repository.BandError
import com.example.guardband.data.repository.BandRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * [BandRepository] whose bands a test sets by hand, mid-test if it likes:
 * pairing, unpairing, another account signing in.
 *
 * A [MutableStateFlow] is fine here, unlike [FakeAlertRepository]: the same
 * list twice means nothing changed, which is exactly what the readers
 * de-duplicate anyway.
 */
class FakeBandRepository(bands: List<PairedBand> = listOf(wearer(BAND_ID))) : BandRepository {

    val bands = MutableStateFlow(bands)

    override fun observeBands(): Flow<List<PairedBand>> = bands

    /** What [claimBand] answers; success by default. */
    var claimResult: Result<Unit> = Result.success(Unit)

    /** Every id [claimBand] was asked to claim, in order. */
    val claimed = mutableListOf<String>()

    /**
     * Runs after a successful claim: where a test mirrors what the real write
     * also stores (the account's band and role) into its profile fake.
     */
    var onClaimed: (String) -> Unit = {}

    /**
     * Band ids another account owns, and their owner. Claiming one fails with
     * [BandError.AlreadyClaimed] and changes nothing, as `ownerUid` is
     * write-once in the rules.
     */
    val ownedByOthers = mutableMapOf<String, String>()

    /** Like the real one: a successful claim replaces the worn band. */
    override suspend fun claimBand(deviceId: String): Result<Unit> {
        claimed += deviceId
        if (deviceId in ownedByOthers) return Result.failure(BandError.AlreadyClaimed)
        if (claimResult.isSuccess) {
            onClaimed(deviceId)
            bands.value = listOf(wearer(deviceId)) +
                bands.value.filter { it.relation == BandRelation.WATCHER && it.deviceId != deviceId }
        }
        return claimResult
    }

    /** What [removeOwnBandRecords] answers; success by default. */
    var removeRecordsResult: Result<Unit> = Result.success(Unit)

    var removeRecordsCalls = 0
        private set

    /** Runs on each [removeOwnBandRecords] call, for a test to record the order of steps. */
    var onRemoveRecords: () -> Unit = {}

    override suspend fun removeOwnBandRecords(): Result<Unit> {
        removeRecordsCalls++
        onRemoveRecords()
        return removeRecordsResult
    }

    var wipeReportsResult: Result<Unit> = Result.success(Unit)

    var wipeReportsCalls = 0
        private set

    /** Runs on each [wipeOwnBandReports] call, for a test to record the order of steps. */
    var onWipeReports: () -> Unit = {}

    override suspend fun wipeOwnBandReports(): Result<Unit> {
        wipeReportsCalls++
        onWipeReports()
        return wipeReportsResult
    }

    companion object {
        const val BAND_ID = "guardband-001"

        fun wearer(deviceId: String) = PairedBand(deviceId, BandRelation.WEARER)

        fun watcher(deviceId: String) = PairedBand(deviceId, BandRelation.WATCHER)
    }
}
