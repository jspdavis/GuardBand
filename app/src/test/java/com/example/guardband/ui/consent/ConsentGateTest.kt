package com.example.guardband.ui.consent

import com.example.guardband.data.model.ConsentRecord
import com.example.guardband.data.repository.UserProfileRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A missing record, or one older than [ConsentGate.MINIMUM_VERSION], triggers the gate. */
class ConsentGateTest {

    @Test
    fun `no record needs consent`() {
        assertTrue(ConsentGate.needsConsent(null))
    }

    @Test
    fun `a record at 1_0 needs consent again`() {
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "1.0")))
    }

    @Test
    fun `a record at 1_4, the last before Circles, needs consent again`() {
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "1.4")))
    }

    /** Notice 1.6 (2026-12-10) put the wearer's contacts on the band. */
    @Test
    fun `a record at 1_5, the last before the Safety tab, needs consent again`() {
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "1.5")))
    }

    /** Notice 1.9 (2026-12-12) put the live incident page on the web. */
    @Test
    fun `a record at 1_8, the last before the live incident page, needs consent again`() {
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "1.8")))
    }

    @Test
    fun `a record at the minimum version does not`() {
        assertFalse(ConsentGate.needsConsent(ConsentRecord(version = ConsentGate.MINIMUM_VERSION)))
    }

    @Test
    fun `a record at the current version does not`() {
        assertFalse(
            ConsentGate.needsConsent(ConsentRecord(version = UserProfileRepository.CONSENT_VERSION))
        )
    }

    /** Raising the minimum above what the app writes would lock everybody out. */
    @Test
    fun `the minimum is never above the version the app records`() {
        assertFalse(ConsentGate.isOlder(UserProfileRepository.CONSENT_VERSION, ConsentGate.MINIMUM_VERSION))
    }

    @Test
    fun `a later version does not, compared as numbers`() {
        assertFalse(ConsentGate.needsConsent(ConsentRecord(version = "1.10")))
        assertFalse(ConsentGate.needsConsent(ConsentRecord(version = "2.0")))
        assertTrue(ConsentGate.isOlder("1.9", "1.10"))
    }

    /** Agreeing again is the safe answer, and the write stores a good version. */
    @Test
    fun `a record with no or an unreadable version needs consent again`() {
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "")))
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "one.five")))
        assertTrue(ConsentGate.needsConsent(ConsentRecord(version = "1.5.1")))
    }
}
