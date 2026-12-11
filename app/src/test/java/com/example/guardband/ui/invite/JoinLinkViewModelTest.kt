package com.example.guardband.ui.invite

import com.example.guardband.data.repository.InviteCode
import com.example.guardband.data.repository.PendingInviteStore
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A tapped `/join` link only ever holds a code; it never joins. A link the
 * parser refuses holds nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JoinLinkViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val store = FakePendingInviteStore()
    private val vm = JoinLinkViewModel(store, host = "guardband-aae65.web.app", path = "/join", clock = { 42L })

    @Test
    fun `a good link holds its code and continues`() = runTest {
        vm.onLinkOpened("https://guardband-aae65.web.app/join?c=abcd-2345")

        assertEquals(JoinLinkEvent.Continue, vm.events.first())
        assertEquals("ABCD2345", store.code)
        assertEquals(42L, store.savedAt)
    }

    @Test
    fun `a bad link holds nothing and says so`() = runTest {
        store.save("KEEPME22", 1L)
        vm.onLinkOpened("https://evil.example/join?c=ABCD2345")

        assertEquals(JoinLinkEvent.InvalidLink, vm.events.first())
        assertEquals("KEEPME22", store.code)
    }

    @Test
    fun `no data at all is a bad link`() = runTest {
        vm.onLinkOpened(null)
        assertEquals(JoinLinkEvent.InvalidLink, vm.events.first())
        assertNull(store.code)
    }

    @Test
    fun `a second call is ignored, so a rotation is not a second link`() = runTest {
        vm.onLinkOpened("https://guardband-aae65.web.app/join?c=ABCD2345")
        vm.onLinkOpened("https://guardband-aae65.web.app/join?c=ZZZZ2222")
        assertEquals("ABCD2345", store.code)
    }

    @Test
    fun `a held code is fresh for just under a day`() {
        assertTrue(PendingInviteStore.isFresh(0L, InviteCode.TTL_MS - 1))
        assertFalse(PendingInviteStore.isFresh(0L, InviteCode.TTL_MS))
        // A clock moved back keeps the invite rather than losing it.
        assertTrue(PendingInviteStore.isFresh(1_000L, 0L))
    }

    @Test
    fun `the share text carries the link and the readable code`() {
        val text = InviteShareText.forCode("https://h/join?c=ABCD2345", "ABCD2345")
        assertTrue(text.contains("https://h/join?c=ABCD2345"))
        assertTrue(text.contains("ABCD-2345"))
        assertTrue(text.contains("24 hours"))
        // The guardian's reminder (2026-12-11): the alarm needs the watch on.
        assertTrue(text.contains("turn on alert notifications"))
    }

    @Test
    fun `the share text shows the code as the screens do, and the full link with the bare code`() {
        val link = com.example.guardband.utils.HostedPages.joinUrl("guardband-aae65.web.app", "/join", "ABCD2345")
        val text = InviteShareText.forCode(link, "ABCD2345")

        assertTrue(text, text.contains("https://guardband-aae65.web.app/join?c=ABCD2345"))
        // The code as the invite step and Manage Circle show it...
        assertTrue(text, text.contains("enter the code ${InviteCode.display("ABCD2345")}."))
        // ...and no talk of a hyphen: it is simply shown.
        assertFalse(text, text.contains("hyphen", ignoreCase = true))
    }

    @Test
    fun `the display form types back to the same code`() {
        assertEquals("ABCD-2345", InviteCode.display("ABCD2345"))
        assertEquals("ABCD2345", InviteCode.normalize(InviteCode.display("ABCD2345")))
        assertEquals("ODD", InviteCode.display("ODD"))
    }
}
