package com.example.guardband.ui.incident

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.AlertType
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.ui.alert.PanicViewer
import com.example.guardband.ui.alert.StatusChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The Incident view's one Mark as button (Stitch track_incident_*,
 * 2026-12-12): [IncidentUiState.primaryAction] per viewer and status, and
 * the wearer whose face ends the path.
 */
class IncidentPrimaryActionTest {

    private val panic = Alert(
        schemaVersion = "1.0",
        deviceId = "band-cam",
        type = AlertType.PANIC.name,
        timestamp = "2026-12-12T08:12:00Z",
        sequenceId = 7
    )
    private val incident = Incident(panic = panic, trackingUpdates = emptyList())

    private fun state(
        viewer: PanicViewer,
        status: AlertStatus = AlertStatus.ACTIVE,
        acks: Map<String, Long> = emptyMap(),
        incident: Incident? = this.incident
    ) = IncidentUiState(
        isLoading = false,
        incident = incident,
        status = status,
        viewer = viewer,
        myUid = "uid-me",
        acks = acks
    )

    @Test
    fun `nothing before the panic is read`() {
        assertNull(state(PanicViewer.PRIMARY, incident = null).primaryAction)
    }

    @Test
    fun `a guardian not on it yet is offered Acknowledge`() {
        assertEquals(StatusChoice.ACKNOWLEDGE, state(PanicViewer.PRIMARY).primaryAction)
        assertEquals(StatusChoice.ACKNOWLEDGE, state(PanicViewer.SUPPORTING).primaryAction)
    }

    @Test
    fun `a primary guardian who acknowledged is offered Resolve`() {
        val acked = state(PanicViewer.PRIMARY, acks = mapOf("uid-me" to 1L))
        assertEquals(StatusChoice.RESOLVE, acked.primaryAction)
    }

    @Test
    fun `another guardian's acknowledgement still leaves this one Acknowledge`() {
        val other = state(PanicViewer.PRIMARY, acks = mapOf("uid-other" to 1L))
        assertEquals(StatusChoice.ACKNOWLEDGE, other.primaryAction)
    }

    @Test
    fun `a supporting guardian who acknowledged has nothing left to mark`() {
        assertNull(state(PanicViewer.SUPPORTING, acks = mapOf("uid-me" to 1L)).primaryAction)
    }

    @Test
    fun `the wearer is offered Resolve`() {
        assertEquals(StatusChoice.RESOLVE, state(PanicViewer.WEARER).primaryAction)
    }

    @Test
    fun `nothing once resolved, for anyone`() {
        for (viewer in PanicViewer.values()) {
            assertNull(viewer.name, state(viewer, status = AlertStatus.RESOLVED).primaryAction)
        }
    }

    @Test
    fun `the wearer is the member with the wearer's role`() {
        val wearer = CircleMember(uid = "uid-cam", role = CircleRole.WEARER, displayName = "Camille")
        val guardian = CircleMember(uid = "uid-me", role = CircleRole.GUARDIAN, displayName = "Ana")
        assertEquals(wearer, state(PanicViewer.PRIMARY).copy(members = listOf(guardian, wearer)).wearer)
        assertNull(state(PanicViewer.PRIMARY).copy(members = listOf(guardian)).wearer)
    }
}
