package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert

/**
 * One page of history read backward ([LatestLocatedFinder]'s fetch).
 *
 * @param alerts    the page's parsed entries, newest first.
 * @param rawCount  children read, malformed ones included: fewer than asked
 *                  for means the page reached the start of the history.
 * @param lowestKey the lowest integer-like key in the page, where the next
 *                  page ends; null when the page held none.
 */
internal data class HistoryPage(
    val alerts: List<Alert> = emptyList(),
    val rawCount: Int = 0,
    val lowestKey: Long? = null
)

/**
 * **The band's newest message that carries coordinates, of any type**
 * (2026-12-11): what the Track pin is to stand on. It must not depend on the
 * alert screens' window, so it never reads one.
 *
 * Given `latest` ([next]): when it has a location, that is the answer, with
 * no read at all. That is the usual case, and the only one the Mock Sender
 * produces. When it has none (the firmware omits `location` without a GPS
 * fix), history is paged **backward** from it, [pageSize] entries at a time,
 * one-shot reads through [fetchBefore], until a located entry turns up or the
 * history runs out (no message with coordinates: null).
 *
 * **It remembers how far it has looked.** A band with no fix sends a new
 * `latest` every 5 s while tracking; each one only needs the entries between
 * it and the `latest` already searched from, so a later search stops there
 * and falls back on the answer it found then. An unchanged `latest` (a
 * reconnect) costs no read. A `latest` numbered lower than the one searched
 * from means the history was wiped and the band started again, so it forgets
 * and searches afresh.
 *
 * A failed page fails this answer and changes nothing remembered, so the
 * next `latest` tries again. Not thread-safe: one collector calls [next] at a
 * time (the repository's `mapLatest`, which cancels a search a newer `latest`
 * overtakes; a cancelled search changes nothing remembered either).
 *
 * @param fetchBefore reads the newest [pageSize] history entries keyed below
 *   its first argument (`orderByKey().endAt(before - 1).limitToLast(limit)`).
 */
internal class LatestLocatedFinder(
    private val pageSize: Int = AlertRepository.LOCATED_PAGE_SIZE,
    private val fetchBefore: suspend (before: Long, limit: Int) -> Result<HistoryPage>
) {

    /** The `latest` sequence the remembered [answer] covers everything up to, or null. */
    private var searchedFrom: Long? = null

    /** The newest located entry at or below [searchedFrom]; null when there is none. */
    private var answer: Alert? = null

    /** The newest located message, given the band's `latest` ([latest] null: the band has sent nothing). */
    suspend fun next(latest: Alert?): Result<Alert?> {
        if (latest == null) {
            remember(null, null)
            return Result.success(null)
        }
        if (latest.location != null) {
            remember(latest.sequenceId, latest)
            return Result.success(latest)
        }

        val known = searchedFrom
        // Entries at or below the floor were searched already; null: search everything.
        val floor = if (known != null && known <= latest.sequenceId) known else null
        var before = latest.sequenceId
        while (before > 0 && (floor == null || before - 1 > floor)) {
            val page = fetchBefore(before, pageSize).getOrElse { return Result.failure(it) }
            val located = page.alerts.firstOrNull { it.location != null && (floor == null || it.sequenceId > floor) }
            if (located != null) {
                remember(latest.sequenceId, located)
                return Result.success(located)
            }
            val lowest = page.lowestKey
            if (page.rawCount < pageSize || lowest == null || lowest >= before) break
            before = lowest
        }

        val found = if (floor != null) answer else null
        remember(latest.sequenceId, found)
        return Result.success(found)
    }

    private fun remember(from: Long?, located: Alert?) {
        searchedFrom = from
        answer = located
    }
}
