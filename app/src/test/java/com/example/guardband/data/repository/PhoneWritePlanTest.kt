package com.example.guardband.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account's own number (2026-12-10): what may be stored, and the one write with its copies. */
class PhoneWritePlanTest {

    @Test
    fun `a Philippine mobile in any spelling is stored as +639`() {
        assertEquals(PhoneWritePlan.Input.Store("+639171234567"), PhoneWritePlan.inputOf("0917-123-4567"))
        assertEquals(PhoneWritePlan.Input.Store("+639171234567"), PhoneWritePlan.inputOf("+63 917 123 4567"))
    }

    @Test
    fun `blank removes the number, and anything else is invalid`() {
        assertEquals(PhoneWritePlan.Input.Remove, PhoneWritePlan.inputOf(null))
        assertEquals(PhoneWritePlan.Input.Remove, PhoneWritePlan.inputOf("   "))
        assertEquals(PhoneWritePlan.Input.Invalid, PhoneWritePlan.inputOf("+14155550123"))
        assertEquals(PhoneWritePlan.Input.Invalid, PhoneWritePlan.inputOf("0917"))
    }

    @Test
    fun `a stored or account number from abroad reads as none`() {
        assertEquals("+639171234567", PhoneWritePlan.storedForm("+639171234567"))
        assertNull(PhoneWritePlan.storedForm("+14155550123"))
        assertNull(PhoneWritePlan.storedForm(42L))
        assertNull(PhoneWritePlan.storedForm(null))
    }

    @Test
    fun `one write stores the number with a copy in every guarded Circle`() {
        assertEquals(
            mapOf(
                "users/uid-g/phone" to "+639171234567",
                "circlePhones/bandA/uid-g" to "+639171234567",
                "circlePhones/bandB/uid-g" to "+639171234567"
            ),
            PhoneWritePlan.paths("uid-g", "+639171234567", listOf("bandA", "bandB"))
        )
    }

    @Test
    fun `removing the number removes every copy in the same write`() {
        assertEquals(
            mapOf("users/uid-g/phone" to null, "circlePhones/bandA/uid-g" to null),
            PhoneWritePlan.paths("uid-g", null, listOf("bandA"))
        )
    }
}
