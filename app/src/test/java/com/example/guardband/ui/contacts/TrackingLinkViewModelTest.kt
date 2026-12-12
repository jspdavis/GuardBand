package com.example.guardband.ui.contacts

import com.example.guardband.data.repository.BandError
import com.example.guardband.testing.FakeShareTokenRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Live tracking link card on Safety → Contacts (feature/web-share). */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingLinkViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val token = "AbCdEfGhIjKlMnOpQrSt_-"
    private val url = "https://example.test/live#$token"
    private val repo = FakeShareTokenRepository(Result.success(token))
    private val events = mutableListOf<TrackingLinkEvent>()

    private fun TestScope.open(): TrackingLinkViewModel {
        val vm = TrackingLinkViewModel(repo, linkOf = { "https://example.test/live#$it" })
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.events.collect { events += it }
        }
        return vm
    }

    @Test
    fun `nothing is read until the tab is shown`() = runTest {
        val vm = open()
        advanceUntilIdle()
        assertEquals(TrackingLink.Loading, vm.uiState.value.link)
        assertEquals(0, repo.ensureCalls)
    }

    @Test
    fun `shown with a band gives the link`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Ready(url), vm.uiState.value.link)
        assertEquals(1, repo.ensureCalls)
    }

    @Test
    fun `no band hides the card`() = runTest {
        repo.result = Result.success(null)
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Hidden, vm.uiState.value.link)
    }

    @Test
    fun `a failed first read offers Retry`() = runTest {
        repo.result = Result.failure(BandError.PermissionDenied)
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Failed, vm.uiState.value.link)
    }

    @Test
    fun `Retry reads again and can succeed`() = runTest {
        repo.result = Result.failure(BandError.Network)
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        repo.result = Result.success(token)
        vm.onRetryClicked()
        assertEquals(TrackingLink.Loading, vm.uiState.value.link)
        advanceUntilIdle()
        assertEquals(TrackingLink.Ready(url), vm.uiState.value.link)
        assertEquals(2, repo.ensureCalls)
    }

    @Test
    fun `a failed refresh keeps the link on screen`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        repo.result = Result.failure(BandError.Network)
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Ready(url), vm.uiState.value.link)
    }

    @Test
    fun `a refresh follows a new band`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        repo.result = Result.success("ZZZZZZZZZZZZZZZZZZZZZZ")
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Ready("https://example.test/live#ZZZZZZZZZZZZZZZZZZZZZZ"), vm.uiState.value.link)
    }

    @Test
    fun `a refresh that finds no band hides the card`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        repo.result = Result.success(null)
        vm.onShown()
        advanceUntilIdle()
        assertEquals(TrackingLink.Hidden, vm.uiState.value.link)
    }

    @Test
    fun `showing twice while a read runs reads once`() = runTest {
        val vm = open()
        vm.onShown()
        vm.onShown()
        advanceUntilIdle()
        assertEquals(1, repo.ensureCalls)
    }

    @Test
    fun `Share sends the link in the share text`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        vm.onShareClicked()
        advanceUntilIdle()
        val share = events.single() as TrackingLinkEvent.Share
        assertTrue(share.text.endsWith(url))
        assertEquals(TrackingLinkViewModel.MSG_SHARE_TEXT.format(url), share.text)
    }

    @Test
    fun `Copy sends the bare link`() = runTest {
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        vm.onCopyClicked()
        advanceUntilIdle()
        assertEquals(listOf<TrackingLinkEvent>(TrackingLinkEvent.Copy(url)), events)
    }

    @Test
    fun `Share and Copy do nothing without a link`() = runTest {
        repo.result = Result.failure(BandError.Network)
        val vm = open()
        vm.onShown()
        advanceUntilIdle()
        vm.onShareClicked()
        vm.onCopyClicked()
        advanceUntilIdle()
        assertTrue(events.isEmpty())
    }
}
