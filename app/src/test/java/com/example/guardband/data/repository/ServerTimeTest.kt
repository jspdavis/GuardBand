package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerTimeTest {

    private val phoneNow = 1_765_000_000_000L

    @Test
    fun `a fast phone is corrected back to the server's time`() {
        // Phone two hours fast: the server is behind it.
        assertEquals(phoneNow - 7_200_000L, ServerTime.estimate(phoneNow, -7_200_000L))
    }

    @Test
    fun `a slow phone is corrected forward`() {
        assertEquals(phoneNow + 90_000L, ServerTime.estimate(phoneNow, 90_000L))
    }

    @Test
    fun `an offset delivered as a Double or an Int is used`() {
        assertEquals(phoneNow + 1_500L, ServerTime.estimate(phoneNow, 1_500.7))
        assertEquals(phoneNow - 20L, ServerTime.estimate(phoneNow, -20))
    }

    @Test
    fun `a zero offset is the phone's own time`() {
        assertEquals(phoneNow, ServerTime.estimate(phoneNow, 0L))
    }

    @Test
    fun `no offset, or one that is not a number, is no estimate`() {
        assertNull(ServerTime.estimate(phoneNow, null))
        assertNull(ServerTime.estimate(phoneNow, "123"))
        assertNull(ServerTime.estimate(phoneNow, Double.NaN))
        assertNull(ServerTime.estimate(phoneNow, Double.POSITIVE_INFINITY))
    }
}
