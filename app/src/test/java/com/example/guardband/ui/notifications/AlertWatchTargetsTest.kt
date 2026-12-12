package com.example.guardband.ui.notifications

import com.example.guardband.data.model.Circle
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertWatchTargetsTest {

    private val me = "uid-1"
    private val mine = Circle(id = "band-me", ownerName = "Me Myself", ownerUid = me, bandId = "band-me")
    private val ana = Circle(id = "band-ana", ownerName = "Ana Cruz", ownerUid = "uid-ana", bandId = "band-ana")
    private val ben = Circle(id = "band-ben", ownerName = "Ben", ownerUid = "uid-ben", bandId = "band-ben")

    @Test
    fun `the own band with no name, then each guarded band with its wearer's first name`() {
        assertEquals(
            listOf(
                AlertWatchTarget("band-me", null, guarded = false),
                AlertWatchTarget("band-ana", "Ana", guarded = true),
                AlertWatchTarget("band-ben", "Ben", guarded = true)
            ),
            AlertWatchTargets.of("band-me", listOf(mine, ana, ben), me)
        )
    }

    @Test
    fun `a guardian with no band of their own watches only the Circles`() {
        assertEquals(
            listOf(AlertWatchTarget("band-ana", "Ana", guarded = true)),
            AlertWatchTargets.of(null, listOf(ana), me)
        )
    }

    @Test
    fun `nothing to watch is an empty list`() {
        assertEquals(emptyList<AlertWatchTarget>(), AlertWatchTargets.of(null, emptyList(), me))
    }

    @Test
    fun `a band reachable twice is watched once, the first way`() {
        val sameBand = ben.copy(id = "c-other", ownerName = "Other", bandId = "band-ana")
        assertEquals(
            listOf(AlertWatchTarget("band-ana", "Ana", guarded = true)),
            AlertWatchTargets.of(null, listOf(ana, sameBand), me)
        )
        val ownAgain = ana.copy(bandId = "band-me")
        assertEquals(
            listOf(AlertWatchTarget("band-me", null, guarded = false)),
            AlertWatchTargets.of("band-me", listOf(ownAgain), me)
        )
    }

    @Test
    fun `a wearer with no stored name is still a guarded band, with no name`() {
        assertEquals(
            listOf(AlertWatchTarget("band-ana", null, guarded = true)),
            AlertWatchTargets.of(null, listOf(ana.copy(ownerName = " ")), me)
        )
    }

    @Test
    fun `a Circle with no band is not watched`() {
        assertEquals(emptyList<AlertWatchTarget>(), AlertWatchTargets.of(null, listOf(ana.copy(bandId = null)), me))
    }

    @Test
    fun `a wearer with a display name is named by it (2026-12-12)`() {
        val bunso = ana.copy(ownerNickname = "Bunso")
        assertEquals(
            listOf(AlertWatchTarget("band-ana", "Bunso", guarded = true)),
            AlertWatchTargets.of(null, listOf(bunso), me)
        )
    }
}
