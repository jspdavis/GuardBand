package com.example.guardband.data.model

/**
 * One panic's status as stored at `incidentStatus/{band}/{seq}`, with who set
 * it (Batch C1, 2026-12-10).
 *
 * @param by the writer's uid, or null for a status written before the app
 *   recorded it (or by an older build). A RESOLVED with no [by] never ends a
 *   panic alarm: nobody can say whether the wearer or a primary guardian set it.
 */
data class StatusRecord(val status: AlertStatus, val by: String? = null)

/**
 * Everything the app knows about a band's panics beyond the band's own
 * history: their statuses and the guardians' acknowledgements.
 *
 * @param statuses each panic's [StatusRecord], by `sequenceId`.
 * @param acks each panic's acknowledgements (`incidentAcks/{band}/{seq}`):
 *   guardian uid to the server time it acknowledged.
 */
data class PanicRecords(
    val statuses: Map<Long, StatusRecord> = emptyMap(),
    val acks: Map<Long, Map<String, Long>> = emptyMap()
) {
    /** Who acknowledged the panic numbered [sequenceId], uid to time. */
    fun acksOf(sequenceId: Long): Map<String, Long> = acks[sequenceId].orEmpty()

    fun statusOf(sequenceId: Long): StatusRecord? = statuses[sequenceId]
}
