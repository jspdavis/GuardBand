package com.example.guardband.data.repository

import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.StatusRecord

/**
 * Reads `incidentStatus/{band}` and `incidentAcks/{band}` from the plain
 * values a snapshot gives (`DataSnapshot.value`), so it is a JVM test like
 * [AlertParser]. Forgiving like it too: an entry it cannot read is skipped,
 * never fatal, because one odd record must not hide every other panic's.
 */
object PanicRecordParser {

    const val KEY_STATUS = "status"
    const val KEY_BY = "by"
    const val KEY_AT = "at"

    /** `{ seq: { status, updatedAt, by? } }` to statuses by sequence id. */
    fun statuses(value: Any?): Map<Long, StatusRecord> {
        val node = value as? Map<*, *> ?: return emptyMap()
        val out = mutableMapOf<Long, StatusRecord>()
        for ((key, entry) in node) {
            val seq = key?.toString()?.toLongOrNull() ?: continue
            val fields = entry as? Map<*, *> ?: continue
            out[seq] = StatusRecord(
                status = AlertStatus.fromWire(fields[KEY_STATUS] as? String),
                by = (fields[KEY_BY] as? String)?.takeIf { it.isNotBlank() }
            )
        }
        return out
    }

    /**
     * `{ seq: { uid: { at } } }` to acknowledgements by sequence id. An entry
     * whose time is missing or not a number still counts, at 0: that a
     * guardian is on it matters more than when.
     */
    fun acks(value: Any?): Map<Long, Map<String, Long>> {
        val node = value as? Map<*, *> ?: return emptyMap()
        val out = mutableMapOf<Long, Map<String, Long>>()
        for ((key, entry) in node) {
            val seq = key?.toString()?.toLongOrNull() ?: continue
            val byUid = entry as? Map<*, *> ?: continue
            val acks = mutableMapOf<String, Long>()
            for ((uid, ack) in byUid) {
                val id = uid?.toString()?.takeIf { it.isNotBlank() } ?: continue
                acks[id] = ((ack as? Map<*, *>)?.get(KEY_AT) as? Number)?.toLong() ?: 0L
            }
            if (acks.isNotEmpty()) out[seq] = acks
        }
        return out
    }
}
