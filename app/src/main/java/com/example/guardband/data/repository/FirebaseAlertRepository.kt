package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.CheckIn
import com.example.guardband.data.model.PanicRecords
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * [AlertRepository] on the Realtime Database at `devices/{deviceId}`, matching
 * SCHEMA.md v1.0.
 *
 * **Ordering is by key, deliberately.** History children are keyed by
 * `sequenceId`, and RTDB sorts integer-like keys numerically and ahead of all
 * string keys, so `orderByKey().limitToLast(n)` returns the newest n entries.
 * `orderByChild("sequenceId")` would do the same but would need an
 * `".indexOn": "sequenceId"` rule deployed; `orderByKey` needs none. The
 * results are re-sorted by [Alert.sequenceId] in memory anyway, so a key that
 * is *not* integer-like (a push id, a zero-padded number) degrades the window
 * rather than the order within it.
 *
 * Failures are mapped by [DatabaseError.getCode] through
 * [FirebaseDatabaseErrorMapper] - see its KDoc for why the listener form is
 * used rather than `.await()`.
 *
 * Nothing here logs. An alert carries the wearer's coordinates, which is
 * exactly the kind of thing that must never reach logcat.
 *
 * @param database the shared instance from
 *   [FirebaseProvider][com.example.guardband.data.FirebaseProvider]; the URL
 *   comes from `google-services.json` and is never hardcoded.
 * @param deviceId the band being watched, supplied by
 *   [RepositoryProvider][com.example.guardband.data.RepositoryProvider].
 */
class FirebaseAlertRepository(
    database: FirebaseDatabase,
    private val deviceId: String,
    private val auth: FirebaseAuth? = null
) : AlertRepository {

    private val deviceRef = database.getReference(PATH_DEVICES).child(deviceId)

    /**
     * Panic statuses live outside the band's tree, at `incidentStatus/{id}`,
     * so nothing but the band writes under `devices/` (RTDBS-RULES.md). The
     * owner and the band's guardians read and write them.
     */
    private val statusRef = database.getReference(PATH_INCIDENT_STATUS).child(deviceId)

    /** The guardians' acknowledgements (Batch C1), beside the statuses. */
    private val acksRef = database.getReference(IncidentAckPlan.NODE_INCIDENT_ACKS).child(deviceId)

    override fun observeLatestAlert(): Flow<Result<Alert?>> =
        deviceRef.child(PATH_LATEST).asFlow { snapshot ->
            when {
                // The band has sent nothing yet. Absence is a real answer, not
                // a failure.
                !snapshot.exists() -> Result.success(null)
                else -> AlertParser.parse(snapshot.value)
                    ?.let { Result.success(it) }
                    ?: Result.failure(AlertError.ParseFailure)
            }
        }

    override fun observeAlertHistory(limit: Int): Flow<Result<AlertHistory>> {
        val query = if (limit <= 0 || limit == Int.MAX_VALUE) {
            deviceRef.child(PATH_HISTORY).orderByKey()
        } else {
            deviceRef.child(PATH_HISTORY).orderByKey().limitToLast(limit)
        }
        return query.asFlow { snapshot -> Result.success(snapshot.toHistory()) }
    }

    /**
     * One live query per shown type, `orderByChild("type").equalTo(type)
     * .limitToLast(limit)`, merged by [AlertWindow.merge]. Children with
     * equal values are ordered by key, and integer-like keys numerically, so
     * each query holds its type's newest [limit].
     *
     * **Wants `".indexOn": "type"` on `devices/$deviceId/history`**
     * (RTDBS-RULES.md). Without the index deployed the SDK still answers,
     * but by downloading the whole history and filtering on the phone, with
     * a warning in Logcat: correct, just heavier.
     *
     * A failed query fails the read. A lost read ([AlertError.endsAccess])
     * is reported ahead of any other failure, so the screens clear the band.
     */
    override fun observeAlerts(limit: Int): Flow<Result<AlertHistory>> {
        val reads = AlertWindow.SHOWN_TYPES.map { type ->
            val byType = deviceRef.child(PATH_HISTORY).orderByChild(KEY_TYPE).equalTo(type.name)
            val query = if (limit <= 0 || limit == Int.MAX_VALUE) byType else byType.limitToLast(limit)
            query.asFlow { snapshot -> Result.success(snapshot.toHistory()) }
        }
        return combine(reads) { results ->
            val failures = results.mapNotNull { it.exceptionOrNull() }
            val failure = failures.firstOrNull { AlertError.endsAccess(it) } ?: failures.firstOrNull()
            if (failure != null) {
                Result.failure(failure)
            } else {
                Result.success(AlertWindow.merge(results.map { it.getOrThrow() }, limit))
            }
        }.distinctUntilChanged()
    }

    /**
     * The newest panic: `orderByChild("type").equalTo("PANIC").limitToLast(1)`,
     * one child at most, on the `type` index (database-rules.md §16). A
     * malformed newest panic reads as none, as [AlertParser] skips it.
     */
    override fun observeLatestPanic(): Flow<Result<Alert?>> =
        deviceRef.child(PATH_HISTORY).orderByChild(KEY_TYPE).equalTo(AlertType.PANIC.name).limitToLast(1)
            .asFlow { snapshot -> Result.success(snapshot.toHistory().alerts.firstOrNull()) }

    /**
     * `latest`, then [LatestLocatedFinder] for when it has no location. A
     * finder per collection, so two collectors never share what one of them
     * has searched; `mapLatest` drops a search a newer `latest` overtakes.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLatestLocated(): Flow<Result<Alert?>> = flow {
        val finder = LatestLocatedFinder { before, limit -> historyPageBefore(before, limit) }
        emitAll(
            observeLatestAlert().mapLatest { result ->
                result.fold(onSuccess = { finder.next(it) }, onFailure = { Result.failure(it) })
            }
        )
    }.distinctUntilChanged()

    /**
     * One page for [LatestLocatedFinder]: the newest [limit] entries keyed
     * below [before], read once. `endAt` on the key needs no index, for the
     * same reason [observeIncident]'s `startAt` does not. Through the
     * listener so a refusal maps by code; an offline read waits rather than
     * failing, so the timeout is what turns it into an answer.
     */
    private suspend fun historyPageBefore(before: Long, limit: Int): Result<HistoryPage> {
        val query = deviceRef.child(PATH_HISTORY)
            .orderByKey()
            .endAt((before - 1).toString())
            .limitToLast(limit)
        return withTimeoutOrNull(PAGE_READ_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        if (!continuation.isActive) return
                        val page = HistoryPage(
                            alerts = snapshot.toHistory().alerts,
                            rawCount = snapshot.childrenCount.toInt(),
                            lowestKey = snapshot.children.mapNotNull { it.key?.toLongOrNull() }.minOrNull()
                        )
                        continuation.resume(Result.success(page))
                    }

                    override fun onCancelled(error: DatabaseError) {
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(FirebaseDatabaseErrorMapper.mapToAlertError(error)))
                        }
                    }
                }
                query.addListenerForSingleValueEvent(listener)
                continuation.invokeOnCancellation { query.removeEventListener(listener) }
            }
        } ?: Result.failure(AlertError.Network)
    }

    /**
     * The same history query as [observeAlertHistory], so it shares its
     * listener handling: [awaitClose] removes the listener when the collector
     * cancels. The SDK also serves identical queries from one subscription,
     * so the check-in pill and the alert screens together listen to the
     * window once.
     *
     * Deduplicated again after the selector: the window changes whenever the
     * band sends anything, and almost none of that is a check-in, so without
     * this the Track pill would re-render on every tracking ping to say the
     * same thing.
     */
    override fun observeLatestCheckIn(): Flow<Result<CheckIn?>> =
        observeAlertHistory(AlertRepository.DEFAULT_HISTORY_WINDOW)
            .map { result -> result.map(CheckInSelector::latestFrom) }
            .distinctUntilChanged()

    /**
     * `startAt` on the key, so it needs no index either: an integer-like key
     * string compares numerically against integer keys, exactly as the
     * `orderByKey` sort does, so `"120"` starts after `"119"` and not after
     * `"1199"`. A live listener like the others, removed by [awaitClose] when
     * the Incident view's ViewModel is cleared (its screen closes, or Log Out
     * finishes the host).
     */
    override fun observeIncident(panicSequenceId: Long, limit: Int): Flow<Result<AlertHistory>> =
        deviceRef.child(PATH_HISTORY)
            .orderByKey()
            .startAt(panicSequenceId.toString())
            .limitToFirst(limit)
            .asFlow { snapshot -> Result.success(snapshot.toHistory()) }

    override fun observeStatuses(): Flow<Result<Map<Long, AlertStatus>>> =
        statusRef.asFlow { snapshot ->
            val statuses = mutableMapOf<Long, AlertStatus>()
            for (child in snapshot.children) {
                val seq = child.key?.toLongOrNull() ?: continue
                val statusStr = child.child(KEY_STATUS).getValue(String::class.java)
                    ?: (child.value as? Map<*, *>)?.get(KEY_STATUS) as? String
                statuses[seq] = AlertStatus.fromWire(statusStr)
            }
            Result.success(statuses)
        }

    override suspend fun acknowledge(sequenceId: Long): Result<Unit> =
        updateStatus(sequenceId, AlertStatus.ACKNOWLEDGED)

    override suspend fun resolve(sequenceId: Long): Result<Unit> =
        updateStatus(sequenceId, AlertStatus.RESOLVED)

    /**
     * Writes `by`, the session's uid, with every status (Batch C1): the rules
     * accept it only as the writer's own. Without a session (never in the
     * app) the status is written without it, as before.
     */
    override suspend fun updateStatus(sequenceId: Long, status: AlertStatus): Result<Unit> {
        val payload = buildMap<String, Any> {
            put(KEY_STATUS, status.name)
            put(KEY_UPDATED_AT, ServerValue.TIMESTAMP)
            auth?.currentUser?.uid?.let { put(PanicRecordParser.KEY_BY, it) }
        }
        return statusRef.child(sequenceId.toString()).writeValue(payload)
    }

    /**
     * Two listeners, one per node. A failed acknowledgements read (an older
     * ruleset, or a lost grant) reads as none rather than failing the
     * statuses, and they start as none, so the statuses never wait on them.
     */
    override fun observePanicRecords(): Flow<Result<PanicRecords>> {
        val statuses = statusRef.asFlow { snapshot -> Result.success(PanicRecordParser.statuses(snapshot.value)) }
        val acks = acksRef.asFlow { snapshot -> Result.success(PanicRecordParser.acks(snapshot.value)) }
            .map { it.getOrNull().orEmpty() }
            .onStart { emit(emptyMap()) }
        return combine(statuses, acks) { statusResult, ackMap ->
            statusResult.map { PanicRecords(statuses = it, acks = ackMap) }
        }.distinctUntilChanged()
    }

    override suspend fun acknowledgePanic(sequenceId: Long): Result<Unit> {
        val uid = auth?.currentUser?.uid ?: return Result.failure(AlertError.NotSignedIn)
        return acksRef.child(sequenceId.toString()).child(uid)
            .writeValue(mapOf(PanicRecordParser.KEY_AT to ServerValue.TIMESTAMP))
    }

    /**
     * One `setValue` through the completion listener, so a refusal maps by
     * code; an offline write queues rather than failing, so the timeout is
     * what turns it into an answer.
     */
    private suspend fun com.google.firebase.database.DatabaseReference.writeValue(value: Any): Result<Unit> =
        withTimeoutOrNull(STATUS_WRITE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                setValue(value) { error, _ ->
                    if (continuation.isActive) {
                        if (error != null) {
                            continuation.resume(Result.failure(FirebaseDatabaseErrorMapper.mapToAlertError(error)))
                        } else {
                            continuation.resume(Result.success(Unit))
                        }
                    }
                }
            }
        } ?: Result.failure(AlertError.Network)

    /**
     * One malformed entry is skipped and counted, never fatal: a firmware bug
     * in a single row must not hide every good row behind it. The counting and
     * ordering live in [AlertParser.parseHistory] so they are unit-testable
     * without a live database.
     */
    private fun DataSnapshot.toHistory(): AlertHistory =
        AlertParser.parseHistory(children.map { it.value })

    /**
     * Wraps a [Query] in a [callbackFlow], mapping each snapshot with [onValue].
     *
     * The flow stays open on failure so a reconnect can still deliver data,
     * and [awaitClose] removes the listener when the collector cancels - which
     * is what keeps a cleared alert ViewModel from leaking a live RTDB listener.
     *
     * **An emission that says nothing new is dropped here** (2026-11-24).
     * RTDB fires `onDataChange` for a write anywhere under the query, and a
     * reconnect re-delivers the window, so the same history or the same
     * `latest` arrives repeatedly. Every value these flows carry is a data
     * class ([Alert], [AlertHistory], [CheckIn]) or an [AlertError] object, so
     * `distinctUntilChanged` compares them properly, and an unchanged read
     * never reaches a ViewModel - which is what stops the Track map
     * re-rendering, the alert pins being re-chosen and the adapters
     * re-submitting for a snapshot identical to the one on screen. A retry
     * re-subscribes to a **new** flow, so it still reports its first
     * emission, failure included.
     */
    private fun <T> Query.asFlow(
        onValue: (DataSnapshot) -> Result<T>
    ): Flow<Result<T>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(onValue(snapshot))
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(Result.failure(FirebaseDatabaseErrorMapper.mapToAlertError(error)))
            }
        }

        addValueEventListener(listener)
        awaitClose { removeEventListener(listener) }
    }.distinctUntilChanged()

    private companion object {
        const val PATH_DEVICES = "devices"
        const val PATH_LATEST = "latest"
        const val PATH_HISTORY = "history"
        const val PATH_INCIDENT_STATUS = "incidentStatus"
        const val KEY_STATUS = "status"
        const val KEY_TYPE = "type"
        const val KEY_UPDATED_AT = "updatedAt"
        const val STATUS_WRITE_TIMEOUT_MS = 10_000L
        const val PAGE_READ_TIMEOUT_MS = 10_000L
    }
}
