package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertWatchTargetsTest {

    private val me = "uid-1"
    private val mine = Circle(id = "c-own", name = "My Circle", ownerUid = me, bandId = "band-me")
    private val ana = Circle(id = "c-ana", name = "Ana's Circle", ownerUid = "uid-ana", bandId = "band-ana")
    private val ben = Circle(id = "c-ben", name = "Ben", ownerUid = "uid-ben", bandId = "band-ben")

    @Test
    fun `the own band with no name, then each guarded Circle's band with its name`() {
        assertEquals(
            listOf(
                AlertWatchTarget("band-me", null),
                AlertWatchTarget("band-ana", "Ana's Circle"),
                AlertWatchTarget("band-ben", "Ben")
            ),
            AlertWatchTargets.of("band-me", listOf(mine, ana, ben), me)
        )
    }

    @Test
    fun `a guardian with no band of their own watches only the Circles`() {
        assertEquals(
            listOf(AlertWatchTarget("band-ana", "Ana's Circle")),
            AlertWatchTargets.of(null, listOf(ana), me)
        )
    }

    @Test
    fun `nothing to watch is an empty list`() {
        assertEquals(emptyList<AlertWatchTarget>(), AlertWatchTargets.of(null, emptyList(), me))
    }

    @Test
    fun `a band reachable twice is watched once, the first way`() {
        val sameBand = ben.copy(id = "c-other", name = "Other", bandId = "band-ana")
        assertEquals(
            listOf(AlertWatchTarget("band-ana", "Ana's Circle")),
            AlertWatchTargets.of(null, listOf(ana, sameBand), me)
        )
        val ownAgain = ana.copy(bandId = "band-me")
        assertEquals(
            listOf(AlertWatchTarget("band-me", null)),
            AlertWatchTargets.of("band-me", listOf(ownAgain), me)
        )
    }

    @Test
    fun `a Circle with a blank name gets no name in the notification`() {
        assertEquals(
            listOf(AlertWatchTarget("band-ana", null)),
            AlertWatchTargets.of(null, listOf(ana.copy(name = " ")), me)
        )
    }

    @Test
    fun `a Circle with no band is not watched`() {
        assertEquals(emptyList<AlertWatchTarget>(), AlertWatchTargets.of(null, listOf(ana.copy(bandId = null)), me))
    }
}
