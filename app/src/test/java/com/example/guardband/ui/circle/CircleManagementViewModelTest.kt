package com.example.guardband.ui.circle

import com.example.guardband.data.model.Circle
import com.example.guardband.data.model.CircleMember
import com.example.guardband.data.model.CircleRole
import com.example.guardband.data.model.User
import com.example.guardband.data.repository.CircleError
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CircleManagementViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `admin can rename Circle, regenerate code, and remove a member`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "OLD123", Long.MAX_VALUE, memberCount = 2))
        )
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", role = CircleRole.WEARER, isCurrentUser = true),
                CircleMember("uid-2", "Bob", role = CircleRole.GUARDIAN)
            )
        )
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-1", "Alice", "a@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isOwner)

        vm.onRenameCircle("Home Crew")
        advanceUntilIdle()
        assertEquals("Home Crew", vm.uiState.value.circle?.name)

        vm.onRegenerateInviteCode()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.circle?.inviteCode != "OLD123")

        vm.onRemoveMember("uid-2")
        advanceUntilIdle()
        assertEquals(listOf("uid-1"), vm.uiState.value.members.map { it.uid })
    }

    @Test
    fun `a new code with no server time asks the user to check the phone's clock`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "OLD123", Long.MAX_VALUE, memberCount = 1))
        )
        circleRepo.setMembers("c1", listOf(CircleMember("uid-1", "Alice", role = CircleRole.WEARER, isCurrentUser = true)))
        circleRepo.regenerateResult = Result.failure(CircleError.ClockUnavailable)
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-1", "Alice", "a@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        vm.onRegenerateInviteCode()
        advanceUntilIdle()

        assertEquals("OLD123", vm.uiState.value.circle?.inviteCode)
        assertFalse(vm.uiState.value.isMutating)
        assertTrue(events.contains(CircleManagementEvent.ShowMessage(CircleManagementViewModel.MSG_CHECK_CLOCK)))
    }

    @Test
    fun `non-admin cannot rename, regenerate code, or remove members, and can leave`() = runTest {
        val circleRepo = FakeCircleRepository("uid-2", "Bob")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", role = CircleRole.WEARER),
                CircleMember("uid-2", "Bob", role = CircleRole.GUARDIAN, isCurrentUser = true)
            )
        )
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isOwner)

        vm.onRenameCircle("Hacked")
        vm.onRegenerateInviteCode()
        vm.onRemoveMember("uid-1")
        advanceUntilIdle()

        assertEquals("Family", vm.uiState.value.circle?.name)
        assertEquals(3, events.filterIsInstance<CircleManagementEvent.ShowMessage>().count {
            it.text == CircleManagementViewModel.MSG_NOT_AUTHORIZED
        })

        vm.onLeaveCircle()
        advanceUntilIdle()
        assertTrue(events.any { it is CircleManagementEvent.Close })
    }

    @Test
    fun `only the owner manages, even against a member record that says wearer`() = runTest {
        // Two wearer records cannot happen under the rules (a join is always a
        // guardian, and a role cannot change); the screen still goes by ownerUid.
        val circleRepo = FakeCircleRepository("uid-2", "Bob")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", role = CircleRole.WEARER),
                CircleMember("uid-2", "Bob", role = CircleRole.WEARER, isCurrentUser = true)
            )
        )
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isOwner)
        vm.onRegenerateInviteCode()
        advanceUntilIdle()

        assertEquals("CODE11", vm.uiState.value.circle?.inviteCode)
        assertEquals("CODE11", circleRepo.circlesFlow.value.getOrThrow().single().inviteCode)
        assertTrue(events.contains(CircleManagementEvent.ShowMessage(CircleManagementViewModel.MSG_NOT_AUTHORIZED)))
    }

    @Test
    fun `the owner deletes the Circle and the screen closes, a guardian cannot`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", role = CircleRole.WEARER, isCurrentUser = true),
                CircleMember("uid-2", "Bob", role = CircleRole.GUARDIAN)
            )
        )
        val owner = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-1", "Alice", "a@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { owner.events.collect { events += it } }
        advanceUntilIdle()
        assertTrue(owner.uiState.value.isOwner)

        owner.onDeleteCircleClicked()
        owner.onDeleteWarningAccepted()
        owner.onDeleteConfirmed()
        advanceUntilIdle()

        assertTrue(circleRepo.circlesFlow.value.getOrThrow().isEmpty())
        assertTrue(events.contains(CircleManagementEvent.ShowMessage(CircleManagementViewModel.MSG_CIRCLE_DELETED)))
        assertTrue(events.any { it is CircleManagementEvent.Close })

        val guardianRepo = FakeCircleRepository("uid-2", "Bob")
        guardianRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        guardianRepo.setMembers("c1", listOf(CircleMember("uid-2", "Bob", role = CircleRole.GUARDIAN, isCurrentUser = true)))
        val guardian = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = guardianRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        advanceUntilIdle()
        assertFalse(guardian.uiState.value.isOwner)
        guardian.onDeleteCircleClicked()
        guardian.onDeleteWarningAccepted()
        guardian.onDeleteConfirmed()
        advanceUntilIdle()
        assertEquals(DeleteStep.NONE, guardian.uiState.value.deleteStep)
        assertEquals(1, guardianRepo.circlesFlow.value.getOrThrow().size)
    }

    // ── Deleting takes two confirmations (2026-12-07) ────────────────────────

    private class OwnerScreen(
        val vm: CircleManagementViewModel,
        val repo: FakeCircleRepository,
        val events: MutableList<CircleManagementEvent>
    ) {
        val circleCount: Int get() = repo.circlesFlow.value.getOrThrow().size
    }

    private fun kotlinx.coroutines.test.TestScope.ownerScreen(): OwnerScreen {
        val repo = FakeCircleRepository("uid-1", "Alice")
        repo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        repo.setMembers("c1", listOf(CircleMember("uid-1", "Alice", role = CircleRole.WEARER, isCurrentUser = true)))
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = repo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-1", "Alice", "a@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()
        return OwnerScreen(vm, repo, events)
    }

    @Test
    fun `Delete opens the warning, Continue the final dialog, and only its Delete deletes`() = runTest {
        val s = ownerScreen()

        s.vm.onDeleteCircleClicked()
        advanceUntilIdle()
        assertEquals(DeleteStep.WARNING, s.vm.uiState.value.deleteStep)
        assertEquals(1, s.circleCount)

        s.vm.onDeleteWarningAccepted()
        // The warning closing after its own Continue changes nothing.
        s.vm.onDeleteDialogDismissed(DeleteStep.WARNING)
        advanceUntilIdle()
        assertEquals(DeleteStep.FINAL, s.vm.uiState.value.deleteStep)
        assertEquals(1, s.circleCount)

        s.vm.onDeleteConfirmed()
        s.vm.onDeleteDialogDismissed(DeleteStep.FINAL)
        advanceUntilIdle()
        assertEquals(DeleteStep.NONE, s.vm.uiState.value.deleteStep)
        assertEquals(0, s.circleCount)
        assertTrue(s.events.any { it is CircleManagementEvent.Close })
    }

    @Test
    fun `Cancel or Back on the warning deletes nothing`() = runTest {
        val s = ownerScreen()

        s.vm.onDeleteCircleClicked()
        s.vm.onDeleteDialogDismissed(DeleteStep.WARNING)
        advanceUntilIdle()

        assertEquals(DeleteStep.NONE, s.vm.uiState.value.deleteStep)
        // A late Continue or Delete from a closed dialog does nothing either.
        s.vm.onDeleteWarningAccepted()
        s.vm.onDeleteConfirmed()
        advanceUntilIdle()
        assertEquals(DeleteStep.NONE, s.vm.uiState.value.deleteStep)
        assertEquals(1, s.circleCount)
        assertTrue(s.events.none { it is CircleManagementEvent.Close })
    }

    @Test
    fun `Cancel or Back on the final dialog deletes nothing`() = runTest {
        val s = ownerScreen()

        s.vm.onDeleteCircleClicked()
        s.vm.onDeleteWarningAccepted()
        s.vm.onDeleteDialogDismissed(DeleteStep.FINAL)
        advanceUntilIdle()

        assertEquals(DeleteStep.NONE, s.vm.uiState.value.deleteStep)
        s.vm.onDeleteConfirmed()
        advanceUntilIdle()
        assertEquals(1, s.circleCount)
        assertTrue(s.events.none { it is CircleManagementEvent.Close })
    }

    @Test
    fun `the first confirmation alone never deletes`() = runTest {
        val s = ownerScreen()

        // Delete straight from the warning, skipping the final dialog.
        s.vm.onDeleteCircleClicked()
        s.vm.onDeleteConfirmed()
        advanceUntilIdle()
        assertEquals(DeleteStep.WARNING, s.vm.uiState.value.deleteStep)

        // And with no dialog open at all.
        s.vm.onDeleteDialogDismissed(DeleteStep.WARNING)
        s.vm.onDeleteConfirmed()
        advanceUntilIdle()

        assertEquals(1, s.circleCount)
    }

    @Test
    fun `a guardian is never shown the delete dialogs`() = runTest {
        val repo = FakeCircleRepository("uid-2", "Bob")
        repo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = repo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        vm.onDeleteCircleClicked()
        advanceUntilIdle()

        assertEquals(DeleteStep.NONE, vm.uiState.value.deleteStep)
        assertTrue(events.contains(CircleManagementEvent.ShowMessage(CircleManagementViewModel.MSG_NOT_AUTHORIZED)))
    }

    @Test
    fun `a delete that fails keeps the screen and says why`() = runTest {
        val circleRepo = FakeCircleRepository("uid-1", "Alice")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 1))
        )
        circleRepo.setMembers("c1", listOf(CircleMember("uid-1", "Alice", role = CircleRole.WEARER, isCurrentUser = true)))
        circleRepo.deleteResult = Result.failure(CircleError.Network)
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-1", "Alice", "a@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        vm.onDeleteCircleClicked()
        vm.onDeleteWarningAccepted()
        vm.onDeleteConfirmed()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isMutating)
        assertTrue(events.contains(CircleManagementEvent.ShowMessage(CircleManagementViewModel.MSG_NETWORK)))
        assertTrue(events.none { it is CircleManagementEvent.Close })
    }

    @Test
    fun `being removed while viewing CircleManagement closes screen immediately`() = runTest {
        val circleRepo = FakeCircleRepository("uid-2", "Bob")
        circleRepo.circlesFlow.value = Result.success(
            listOf(Circle("c1", "Family", "uid-1", "CODE11", Long.MAX_VALUE, memberCount = 2))
        )
        circleRepo.setMembers(
            "c1",
            listOf(
                CircleMember("uid-1", "Alice", role = CircleRole.WEARER),
                CircleMember("uid-2", "Bob", role = CircleRole.GUARDIAN, isCurrentUser = true)
            )
        )
        val vm = CircleManagementViewModel(
            circleId = "c1",
            circleRepository = circleRepo,
            authRepository = FakeAuthRepository(signedIn = true, user = User("uid-2", "Bob", "b@g.com")),
            alertRepositoryForBand = { FakeAlertRepository() },
            staleTicks = emptyFlow()
        )
        val events = mutableListOf<CircleManagementEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        circleRepo.failMembers("c1", CircleError.PermissionDenied)
        advanceUntilIdle()

        assertTrue(events.any { it is CircleManagementEvent.Close })
    }
}
