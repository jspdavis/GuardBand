package com.example.guardband.data.repository

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertType

/**
 * The alert screens' window **without tracking updates in it** (2026-12-11).
 *
 * D3's window was the newest [AlertRepository.DEFAULT_HISTORY_WINDOW] *raw*
 * history entries. A band tracking every 5 s after a panic filled it with
 * `TRACKING_UPDATE`s, which the screens hide, so the panic itself fell out of
 * Track's signal card, the recent-alerts sheet, Alert history and
 * `bandPanic` after about 8 minutes. [AlertRepository.observeAlerts] reads one
 * query per shown type instead (`orderByChild("type").equalTo(type)
 * .limitToLast(limit)`), and [merge] cuts their union to the newest [limit].
 *
 * Each typed query returns that type's newest [limit] entries (RTDB orders
 * children with equal values by key, and integer-like keys numerically), so
 * the union always holds the newest [limit] alerts of the three types
 * together: nothing newer can be missing from it.
 *
 * Pure, so it is tested on the JVM; [FirebaseAlertRepository] feeds it the
 * three reads and [InMemoryAlertRepository] the result of [of].
 */
internal object AlertWindow {

    /**
     * The types the alert screens show, one query each: every SCHEMA.md v1.0
     * type but `TRACKING_UPDATE` (D1). The rules refuse any other `type`, so
     * D1's "Unknown alert" can no longer reach `history`; an unknown type
     * written before the rules checked it is still in the bell inbox, which
     * reads the whole history.
     */
    val SHOWN_TYPES: List<AlertType> = listOf(AlertType.PANIC, AlertType.CHECKIN, AlertType.LOW_BATTERY)

    /**
     * The newest [limit] alerts of [perType], newest first.
     *
     * [AlertHistory.rawCount] and [AlertHistory.malformedCount] are the sums
     * over the reads, before the cut, so the empty state still tells "nothing
     * sent" from "nothing readable". A tracking update is dropped even if a
     * read held one (it cannot, from a typed query), and an entry two reads
     * share is kept once.
     *
     * @param limit as [AlertRepository.observeAlerts]'s; 0 or less, or
     *   `Int.MAX_VALUE`, means no cut.
     */
    fun merge(perType: List<AlertHistory>, limit: Int): AlertHistory {
        val merged = perType.asSequence()
            .flatMap { it.alerts.asSequence() }
            .filter { it.alertType() != AlertType.TRACKING_UPDATE }
            .distinctBy { it.sequenceId }
            .sortedByDescending { it.sequenceId }
            .toList()
        return AlertHistory(
            alerts = if (isUnlimited(limit)) merged else merged.take(limit),
            rawCount = perType.sumOf { it.rawCount },
            malformedCount = perType.sumOf { it.malformedCount }
        )
    }

    /**
     * What the typed queries would return over [all], merged: the in-memory
     * stand-in for the server side, so a test double answers exactly as the
     * Firebase repository does.
     */
    fun of(all: List<Alert>, limit: Int): AlertHistory =
        merge(
            SHOWN_TYPES.map { type ->
                val ofType = all.filter { it.type == type.name }.sortedBy { it.sequenceId }
                val window = if (isUnlimited(limit)) ofType else ofType.takeLast(limit)
                AlertHistory(alerts = window.sortedByDescending { it.sequenceId }, rawCount = window.size)
            },
            limit
        )

    private fun isUnlimited(limit: Int): Boolean = limit <= 0 || limit == Int.MAX_VALUE
}
