package com.example.guardband.ui.track

import com.example.guardband.data.model.Circle
import com.example.guardband.data.repository.CircleSelectionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackViewsTest {

    private val me = "uid-1"
    private val mine = Circle(id = "c-own", ownerUid = me, bandId = "band-me")
    private val ana = Circle(id = "c-ana", ownerUid = "uid-ana", bandId = "band-ana")
    private val ben = Circle(id = "c-ben", ownerUid = "uid-ben", bandId = "band-ben")

    @Test
    fun `the own band first, then each guarded Circle in order`() {
        assertEquals(
            listOf(TrackView.Own("band-me"), TrackView.Guarding(ana), TrackView.Guarding(ben)),
            TrackViews.of("band-me", listOf(ana, mine, ben), me)
        )
    }

    @Test
    fun `the Circle the account owns is not a view of its own`() {
        assertEquals(listOf(TrackView.Own("band-me")), TrackViews.of("band-me", listOf(mine), me))
    }

    @Test
    fun `no own band leaves only the guarded Circles`() {
        assertEquals(listOf(TrackView.Guarding(ana)), TrackViews.of(null, listOf(ana), me))
    }

    @Test
    fun `a Circle with no band, or a blank one, is skipped`() {
        val none = ana.copy(id = "c-none", bandId = null)
        val blank = ana.copy(id = "c-blank", bandId = "")
        assertEquals(emptyList<TrackView>(), TrackViews.of(null, listOf(none, blank), me))
    }

    @Test
    fun `a Circle listed twice is one view`() {
        assertEquals(listOf(TrackView.Guarding(ana)), TrackViews.of(null, listOf(ana, ana), me))
    }

    @Test
    fun `the views' keys are the personal id and the Circle ids`() {
        assertEquals(CircleSelectionStore.PERSONAL_MODE_ID, TrackView.Own("band-me").key)
        assertEquals("c-ana", TrackView.Guarding(ana).key)
        assertEquals("band-ana", TrackView.Guarding(ana).bandId)
    }

    @Test
    fun `choose keeps a stored view that is still offered`() {
        val views = TrackViews.of("band-me", listOf(ana, ben), me)
        assertEquals(TrackView.Guarding(ben), TrackViews.choose(views, "c-ben"))
    }

    @Test
    fun `choose falls back to the own band, then the first Circle, then nothing`() {
        val withOwn = TrackViews.of("band-me", listOf(ana), me)
        assertEquals(TrackView.Own("band-me"), TrackViews.choose(withOwn, "c-gone"))
        assertEquals(TrackView.Own("band-me"), TrackViews.choose(withOwn, null))

        val guardianOnly = TrackViews.of(null, listOf(ana, ben), me)
        assertEquals(TrackView.Guarding(ana), TrackViews.choose(guardianOnly, CircleSelectionStore.PERSONAL_MODE_ID))

        assertNull(TrackViews.choose(emptyList(), null))
    }

    @Test
    fun `the owned Circle is the one whose owner is the account`() {
        assertEquals(mine, TrackViews.ownedCircleOf(listOf(ana, mine), me))
        assertNull(TrackViews.ownedCircleOf(listOf(ana), me))
        assertNull(TrackViews.ownedCircleOf(listOf(mine), null))
    }

    @Test
    fun `the switcher labels a wearer by display name, else first name (2026-12-12)`() {
        val anaCruz = ana.copy(ownerName = "Ana Cruz", ownerNickname = "Bunso")
        val benReyes = ben.copy(ownerName = "Ben Reyes")
        val labels = TrackViews.labelsOf(TrackViews.of("band-me", listOf(anaCruz, benReyes), me))
        assertEquals(mapOf("c-ana" to "Bunso", "c-ben" to "Ben"), labels)
    }
}
