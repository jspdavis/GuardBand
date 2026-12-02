package com.example.guardband.ui.track

import com.example.guardband.data.model.Alert
import com.example.guardband.data.model.ConnectedWearer
import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import com.example.guardband.testing.FakeAlertRepository
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandSelectionStore
import com.example.guardband.testing.FakeMapLayerPrefs
import com.example.guardband.testing.FakeWearerConnectionRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * Track's wearer switcher: which wearer it picks, what it does with one
 * who has not claimed a band, and ensuring monitored wearer profile pictures
 * & information belong to the selected wearer (never stale from User A).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackViewModelWearerSwitcherTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val userAPhoto = "https://lh3.googleusercontent.com/a/userA=s96-c"
    private val anaPhoto = "https://lh3.googleusercontent.com/a/ana=s96-c"
    private val ana = ConnectedWearer("uidAna", "Ana Reyes", deviceId = "bandAna", photoUrl = anaPhoto)
    private val carlosNoPhoto = ConnectedWearer("uidCarlos", "Carlos Diaz", deviceId = "bandCarlos", photoUrl = null)
    private val ben = ConnectedWearer("uidBen", "Ben", deviceId = null)

    private val connections = FakeWearerConnectionRepository()
    private val store = FakeBandSelectionStore()

    private fun viewModel(
        alertRepo: FakeAlertRepository = FakeAlertRepository(),
        auth: FakeAuthRepository = FakeAuthRepository(
            signedIn = true,
            providers = setOf(SignInProvider.GOOGLE),
            user = User("uidA", "User A", "a@guardband.com", userAPhoto)
        )
    ) = TrackViewModel(
        alertRepo,
        auth,
        FakeMapLayerPrefs(),
        clock = object : Clock { override fun nowMillis() = 0L },
        staleTicks = emptyFlow(),
        wearerConnectionRepository = connections,
        bandSelectionStore = store
    )

    @Test
    fun `on first load it switches to the first wearer with a band, skipping one without`() = runTest {
        val vm = viewModel()

        connections.wearers.value = Result.success(listOf(ben, ana))
        advanceUntilIdle()

        assertEquals("bandAna", store.selected.value)
        assertEquals("uidAna", vm.uiState.value.selectedWearerUid)
        assertEquals(listOf(ben, ana), vm.uiState.value.connectedWearers)
    }

    @Test
    fun `a wearer with no band is never picked by itself, so My Band stays`() = runTest {
        val vm = viewModel()

        connections.wearers.value = Result.success(listOf(ben))
        advanceUntilIdle()

        assertNull(store.selected.value)
        assertNull(vm.uiState.value.selectedWearerUid)
    }

    @Test
    fun `picking a wearer with no band says why and changes nothing`() = runTest {
        val vm = viewModel()
        connections.wearers.value = Result.success(listOf(ben))
        advanceUntilIdle()

        vm.onWearerSelected("uidBen")

        assertEquals(
            TrackViewModel.MSG_WEARER_NO_BAND,
            (vm.events.first() as TrackEvent.ShowMessage).text
        )
        assertNull(store.selected.value)
        assertNull(vm.uiState.value.selectedWearerUid)
    }

    @Test
    fun `picking a wearer with a band shows that band, and My Band goes back`() = runTest {
        val vm = viewModel()
        connections.wearers.value = Result.success(listOf(ben))
        advanceUntilIdle()
        connections.wearers.value = Result.success(listOf(ben, ana))
        advanceUntilIdle()

        vm.onWearerSelected("uidAna")
        assertEquals("bandAna", store.selected.value)
        assertEquals("uidAna", vm.uiState.value.selectedWearerUid)

        vm.onWearerSelected(null)
        assertNull(store.selected.value)
        assertNull(vm.uiState.value.selectedWearerUid)
    }

    @Test
    fun `monitoring User B shows User B profile picture and switching back restores User A`() = runTest {
        val vm = viewModel()
        assertEquals("https://lh3.googleusercontent.com/a/userA=s288-c", vm.uiState.value.markerFace.photoUrl)
        assertEquals("UA", vm.uiState.value.markerFace.initials)

        connections.wearers.value = Result.success(listOf(ana, carlosNoPhoto))
        advanceUntilIdle()

        // Switched to Ana -> must show Ana's photo and initials, NOT User A's
        assertEquals("uidAna", vm.uiState.value.selectedWearerUid)
        assertEquals("https://lh3.googleusercontent.com/a/ana=s288-c", vm.uiState.value.markerFace.photoUrl)
        assertEquals("AR", vm.uiState.value.markerFace.initials)

        // Switch to Carlos (no uploaded photo) -> must NOT keep Ana's or User A's photo
        vm.onWearerSelected("uidCarlos")
        assertNull(vm.uiState.value.markerFace.photoUrl)
        assertEquals("CD", vm.uiState.value.markerFace.initials)

        // Switch back to My Band (User A) -> restores User A's photo and initials
        vm.onWearerSelected(null)
        assertEquals("https://lh3.googleusercontent.com/a/userA=s288-c", vm.uiState.value.markerFace.photoUrl)
        assertEquals("UA", vm.uiState.value.markerFace.initials)
    }

    @Test
    fun `switching wearers clears stale location and battery from previous user`() = runTest {
        val repo = FakeAlertRepository()
        val vm = viewModel(alertRepo = repo)
        repo.emitLatest(
            Alert(
                schemaVersion = "1.0",
                deviceId = "guardband-001",
                type = "TRACKING_UPDATE",
                timestamp = "2026-10-09T08:53:20Z",
                location = Alert.Location(10.3, 123.8, 5.0),
                battery = Alert.Battery(90, false),
                sequenceId = 1
            )
        )
        advanceUntilIdle()
        assertEquals(10.3, vm.uiState.value.location?.lat)

        connections.wearers.value = Result.success(listOf(ana))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.hasReported)
        assertNull(vm.uiState.value.location)
        assertNull(vm.uiState.value.battery)
    }
}
