package com.example.guardband.ui.notifications

import com.example.guardband.data.repository.AlertError
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The inbox's wording for a failed read, one case per [AlertError]. The
 * ViewModel is built inside each test (handoff §9), with no ticker.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `each alert error gets its own wording`() = runTest {
        val cases = mapOf(
            AlertError.Network to NotificationsViewModel.MSG_NETWORK,
            AlertError.PermissionDenied to NotificationsViewModel.MSG_PERMISSION_DENIED,
            AlertError.NotSignedIn to NotificationsViewModel.MSG_NOT_SIGNED_IN,
            AlertError.ParseFailure to NotificationsViewModel.MSG_UNREADABLE,
            AlertError.NoBand to NotificationsViewModel.MSG_NO_BAND,
            AlertError.Unknown(-9) to NotificationsViewModel.MSG_LOAD_FAILED
        )

        for ((error, expected) in cases) {
            val repository = FakeAlertRepository()
            repository.failHistory(error)
            val vm = NotificationsViewModel(repository, ticks = emptyFlow())

            val state = vm.uiState.first { it.errorMessage != null }

            assertEquals("wording for $error", expected, state.errorMessage)
        }
    }

    @Test
    fun `losing the band clears the inbox instead of keeping it`() = runTest {
        val repository = FakeAlertRepository(
            com.example.guardband.data.repository.AlertHistory(
                alerts = listOf(FakeAlertRepository.alert(1, "PANIC")), rawCount = 1, malformedCount = 0
            )
        )
        val vm = NotificationsViewModel(repository, ticks = emptyFlow())
        vm.uiState.first { !it.isLoading }

        repository.failHistory(AlertError.PermissionDenied)
        val state = vm.uiState.first { it.errorMessage != null }

        assertEquals(emptyList<Any>(), state.history)
        assertEquals(NotificationsViewModel.MSG_PERMISSION_DENIED, state.errorMessage)
    }

    @Test
    fun `the inbox opens on All`() = runTest {
        val vm = NotificationsViewModel(FakeAlertRepository(), ticks = emptyFlow())

        assertEquals(InboxFilter.ALL, vm.filter.value)
    }

    @Test
    fun `a chip selects its filter and new alerts keep it`() = runTest {
        val repository = FakeAlertRepository(
            com.example.guardband.data.repository.AlertHistory(
                alerts = listOf(FakeAlertRepository.alert(1, "PANIC")), rawCount = 1, malformedCount = 0
            )
        )
        val vm = NotificationsViewModel(repository, ticks = emptyFlow())
        vm.uiState.first { !it.isLoading }

        vm.onFilterSelected(InboxFilter.CHECKIN)
        repository.emitHistory(
            com.example.guardband.data.repository.AlertHistory(
                alerts = listOf(
                    FakeAlertRepository.alert(2, "CHECKIN"),
                    FakeAlertRepository.alert(1, "PANIC")
                ),
                rawCount = 2,
                malformedCount = 0
            )
        )
        val state = vm.uiState.first { it.history.size == 2 }

        assertEquals(InboxFilter.CHECKIN, vm.filter.value)
        assertEquals(2, state.history.size)
    }

    @Test
    fun `the screen opens on the menu`() = runTest {
        val vm = NotificationsViewModel(FakeAlertRepository(), ticks = emptyFlow())

        assertEquals(NotificationsPage.MENU, vm.page.value)
    }

    @Test
    fun `a menu row opens its page and Back returns to the menu`() = runTest {
        for (page in listOf(NotificationsPage.INBOX, NotificationsPage.ALERTS)) {
            val vm = NotificationsViewModel(FakeAlertRepository(), ticks = emptyFlow())

            vm.onPageSelected(page)
            assertEquals(page, vm.page.value)

            assertTrue("Back on $page is handled", vm.onBack())
            assertEquals(NotificationsPage.MENU, vm.page.value)
        }
    }

    @Test
    fun `Back on the menu is left to the host`() = runTest {
        val vm = NotificationsViewModel(FakeAlertRepository(), ticks = emptyFlow())

        assertFalse(vm.onBack())
        assertEquals(NotificationsPage.MENU, vm.page.value)
    }

    @Test
    fun `leaving the screen reopens it on the menu, filter kept`() = runTest {
        val vm = NotificationsViewModel(FakeAlertRepository(), ticks = emptyFlow())
        vm.onPageSelected(NotificationsPage.ALERTS)
        vm.onFilterSelected(InboxFilter.PANIC)

        vm.onLeft()

        assertEquals(NotificationsPage.MENU, vm.page.value)
        assertEquals(InboxFilter.PANIC, vm.filter.value)
    }
}
