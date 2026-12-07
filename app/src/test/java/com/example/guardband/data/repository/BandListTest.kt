package com.example.guardband.data.repository

import com.example.guardband.data.DeviceConstants
import com.example.guardband.testing.FakeBandRepository.Companion.watcher
import com.example.guardband.testing.FakeBandRepository.Companion.wearer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which bands an account has: the rule that, wrong, emptied every screen
 * from 2026-11-10 to 2026-11-11 while every other test stayed green.
 *
 * Since 2026-12-06: the account's own band, plus each Circle's band, and no
 * demo band when there is neither.
 */
class BandListTest {

    @Test
    fun `an account with no band and no Circle has no bands at all`() {
        assertEquals(emptyList<Any>(), BandList.of(ownBand = null, circleBands = emptyList()))
    }

    @Test
    fun `the retired demo band is never added as a fallback`() {
        val bands = BandList.of(ownBand = null, circleBands = emptyList())

        assertFalse(bands.any { it.deviceId == DeviceConstants.DEFAULT_DEVICE_ID })
        assertNull(BandSelection.watchedBandOf(bands))
    }

    @Test
    fun `a wearer with no Circle wears its own band`() {
        assertEquals(listOf(wearer("bandA")), BandList.of(ownBand = "bandA", circleBands = emptyList()))
    }

    @Test
    fun `a guardian watches each Circle's band`() {
        val bands = BandList.of(ownBand = null, circleBands = listOf("bandB", "bandC"))

        assertEquals(listOf(watcher("bandB"), watcher("bandC")), bands)
        assertEquals("bandB", BandSelection.watchedBandOf(bands))
        assertNull(BandSelection.ownBandOf(bands))
    }

    @Test
    fun `the own band comes first, so the default rule shows it`() {
        val bands = BandList.of(ownBand = "bandA", circleBands = listOf("bandB"))

        assertEquals(listOf(wearer("bandA"), watcher("bandB")), bands)
        assertEquals("bandA", BandSelection.watchedBandOf(bands))
    }

    @Test
    fun `a wearer's own Circles do not list its band twice`() {
        val bands = BandList.of(ownBand = "bandA", circleBands = listOf("bandA", "bandA", "bandB"))

        assertEquals(listOf(wearer("bandA"), watcher("bandB")), bands)
    }

    @Test
    fun `two Circles of the same wearer list that band once`() {
        val bands = BandList.of(ownBand = null, circleBands = listOf("bandB", "bandB"))

        assertEquals(listOf(watcher("bandB")), bands)
        assertTrue(bands.size == 1)
    }
}
