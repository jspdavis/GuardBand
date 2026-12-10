package com.example.guardband.ui.alert

import com.example.guardband.data.model.AlertStatus
import com.example.guardband.data.model.Circle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A panic's status menu by viewer (Batch C1): Resolve hidden from supporting guardians. */
class PanicChoicesTest {

    private val circle = Circle(id = "bandW", ownerUid = "uid-w", bandId = "bandW", primaryUids = listOf("uid-p"))

    @Test
    fun `the viewer is the wearer, a primary or a supporting guardian`() {
        assertEquals(PanicViewer.WEARER, PanicChoices.viewerOf("uid-w", circle))
        assertEquals(PanicViewer.PRIMARY, PanicChoices.viewerOf("uid-p", circle))
        assertEquals(PanicViewer.SUPPORTING, PanicChoices.viewerOf("uid-s", circle))
    }

    @Test
    fun `an unknown Circle or account counts as supporting`() {
        assertEquals(PanicViewer.SUPPORTING, PanicChoices.viewerOf("uid-w", null))
        assertEquals(PanicViewer.SUPPORTING, PanicChoices.viewerOf(null, circle))
    }

    @Test
    fun `Resolve is the wearer's and a primary's, never a supporting guardian's`() {
        assertEquals(listOf(StatusChoice.ACTIVE, StatusChoice.RESOLVE), PanicChoices.choicesFor(PanicViewer.WEARER))
        assertEquals(
            listOf(StatusChoice.ACTIVE, StatusChoice.ACKNOWLEDGE, StatusChoice.RESOLVE),
            PanicChoices.choicesFor(PanicViewer.PRIMARY)
        )
        assertEquals(listOf(StatusChoice.ACTIVE, StatusChoice.ACKNOWLEDGE), PanicChoices.choicesFor(PanicViewer.SUPPORTING))
    }

    @Test
    fun `only a guardian can acknowledge`() {
        assertFalse(PanicChoices.canAcknowledge(PanicViewer.WEARER))
        assertTrue(PanicChoices.canAcknowledge(PanicViewer.PRIMARY))
        assertTrue(PanicChoices.canAcknowledge(PanicViewer.SUPPORTING))
    }

    @Test
    fun `an Active panic someone acknowledged reads Acknowledged, and Resolved stays Resolved`() {
        assertEquals(AlertStatus.ACKNOWLEDGED, PanicChoices.shownStatus(AlertStatus.ACTIVE, anyAck = true))
        assertEquals(AlertStatus.ACTIVE, PanicChoices.shownStatus(AlertStatus.ACTIVE, anyAck = false))
        assertEquals(AlertStatus.RESOLVED, PanicChoices.shownStatus(AlertStatus.RESOLVED, anyAck = true))
        assertEquals(AlertStatus.ACKNOWLEDGED, PanicChoices.shownStatus(AlertStatus.ACKNOWLEDGED, anyAck = false))
    }

    @Test
    fun `the band's Circle is found by its band`() {
        assertEquals(circle, PanicChoices.circleOf("bandW", listOf(circle)))
        assertNull(PanicChoices.circleOf("bandX", listOf(circle)))
        assertNull(PanicChoices.circleOf(null, listOf(circle)))
    }
}
