package com.example.guardband.ui.track

import com.example.guardband.data.model.Circle
import com.example.guardband.utils.PersonNames
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackViewLabelsTest {

    private fun guarding(band: String, name: String) =
        TrackView.Guarding(Circle(id = band, ownerUid = "uid-$band", ownerName = name, bandId = band))

    @Test
    fun `each guarded band is its wearer's first name, keyed by view`() {
        val views = listOf(TrackView.Own("band-me"), guarding("band-ana", "Ana Cruz"), guarding("band-ben", "Ben"))
        assertEquals(mapOf("band-ana" to "Ana", "band-ben" to "Ben"), TrackViews.labelsOf(views))
    }

    @Test
    fun `two wearers sharing a first name get a last initial`() {
        val views = listOf(guarding("b1", "Ana Cruz"), guarding("b2", "ana reyes"), guarding("b3", "Ben Lim"))
        assertEquals(mapOf("b1" to "Ana C.", "b2" to "ana R.", "b3" to "Ben"), TrackViews.labelsOf(views))
    }

    @Test
    fun `a clashing name with no last word stays as it is, and a blank one is empty`() {
        assertEquals(listOf("Ana", "Ana C.", ""), PersonNames.shortLabels(listOf("Ana", "Ana Maria Cruz", "  ")))
    }

    @Test
    fun `blank names never clash with each other`() {
        assertEquals(listOf("", ""), PersonNames.shortLabels(listOf(null, " ")))
    }
}
