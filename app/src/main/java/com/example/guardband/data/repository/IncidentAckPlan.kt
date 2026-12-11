package com.example.guardband.data.repository

/**
 * The paths that delete acknowledgements (`incidentAcks/{band}/{seq}/{uid}`).
 * Entry by entry, because the rules grant deletes per entry and on nothing
 * above it. Pure, so the choice of paths is a JVM test.
 */
object IncidentAckPlan {

    const val NODE_INCIDENT_ACKS = "incidentAcks"

    /** The one acknowledgement path for [uid] on panic [sequenceId] of [bandId]. */
    fun path(bandId: String, sequenceId: Long, uid: String): String =
        "$NODE_INCIDENT_ACKS/$bandId/$sequenceId/$uid"

    /** Every acknowledgement [memberUid] left on [bandId] (leaving, removal). */
    fun memberDeletions(bandId: String, acks: Map<Long, Map<String, Long>>, memberUid: String): Map<String, Any?> =
        acks.filterValues { memberUid in it }
            .keys
            .associate { seq -> path(bandId, seq, memberUid) to null }

    /** Every acknowledgement on [bandId] (the wearer's panic records wipe). */
    fun allDeletions(bandId: String, acks: Map<Long, Map<String, Long>>): Map<String, Any?> =
        acks.flatMap { (seq, byUid) -> byUid.keys.map { uid -> path(bandId, seq, uid) to null } }
            .toMap()
}
