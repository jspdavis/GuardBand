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

        owner.onDeleteCircle()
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
        guardian.onDeleteCircle()
        advanceUntilIdle()
        assertEquals(1, guardianRepo.circlesFlow.value.getOrThrow().size)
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

        vm.onDeleteCircle()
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
