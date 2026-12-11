package com.example.guardband.ui.alert

import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.Circle

/** Who is looking at a panic, as far as its status menu cares. */
enum class PanicViewer { WEARER, PRIMARY, SUPPORTING }

/** One entry of a panic's status menu. */
enum class StatusChoice { ACTIVE, ACKNOWLEDGE, RESOLVE }

/**
 * The status menu of a panic (Alert history, the Incident view), by viewer
 * (Batch C1, 2026-12-10). Pure, so it is a JVM test.
 *
 * - **Acknowledge** writes the account's acknowledgement
 *   (`incidentAcks`), not a status: it is what stops the primary guardians'
 *   alarms. The wearer has none (the rules refuse it its own panic).
 * - **Resolve** is the wearer's and the primary guardians'. A supporting
 *   guardian's Resolved would not end the parents' alarm, so other guardians
 *   would read "Resolved" while it still rang: hidden from them (UI only; the
 *   rules still allow it).
 * - A viewer whose Circle is not known yet is treated as supporting.
 */
object PanicChoices {

    fun viewerOf(myUid: String?, circle: Circle?): PanicViewer = when {
        myUid == null || circle == null -> PanicViewer.SUPPORTING
        circle.ownerUid == myUid -> PanicViewer.WEARER
        myUid in circle.primaryUids -> PanicViewer.PRIMARY
        else -> PanicViewer.SUPPORTING
    }

    fun choicesFor(viewer: PanicViewer): List<StatusChoice> = when (viewer) {
        PanicViewer.WEARER -> listOf(StatusChoice.ACTIVE, StatusChoice.RESOLVE)
        PanicViewer.PRIMARY -> listOf(StatusChoice.ACTIVE, StatusChoice.ACKNOWLEDGE, StatusChoice.RESOLVE)
        PanicViewer.SUPPORTING -> listOf(StatusChoice.ACTIVE, StatusChoice.ACKNOWLEDGE)
    }

    /** Whether this viewer can acknowledge at all: a guardian of the band. */
    fun canAcknowledge(viewer: PanicViewer): Boolean = viewer != PanicViewer.WEARER

    /**
     * The chip: an Active panic someone acknowledged reads Acknowledged. A
     * stored ACKNOWLEDGED (from before Batch C1) still reads as it did.
     */
    fun shownStatus(status: AlertStatus, anyAck: Boolean): AlertStatus =
        if (status == AlertStatus.ACTIVE && anyAck) AlertStatus.ACKNOWLEDGED else status

    /** The Circle that shares [bandId] (its id, since one Circle per band). */
    fun circleOf(bandId: String?, circles: List<Circle>): Circle? =
        bandId?.let { band -> circles.firstOrNull { it.bandId == band || it.id == band } }
}
