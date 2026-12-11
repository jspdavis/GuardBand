package com.example.guardband.ui.contacts

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a row shows a stored number. */
class PhoneDisplayTest {

    @Test
    fun `a stored Philippine mobile is grouped as the mockup shows it`() {
        assertEquals("+63 917 555 0142", PhoneDisplay.format("+639175550142"))
    }

    @Test
    fun `anything else is shown as stored`() {
        for (stored in listOf("09175550142", "+6391755501", "+14155550142", "", "+63917555014x")) {
            assertEquals(stored, PhoneDisplay.format(stored))
        }
    }
}
