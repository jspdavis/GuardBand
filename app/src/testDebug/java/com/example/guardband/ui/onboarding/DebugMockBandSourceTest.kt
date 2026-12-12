package com.example.guardband.ui.onboarding

import android.content.Context
import android.content.SharedPreferences
import com.example.guardband.data.model.UserRole
import com.example.guardband.data.repository.BandSelection
import com.example.guardband.testing.FakeAlertNotificationPrefs
import com.example.guardband.testing.FakeAuthRepository
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeCircleRepository
import com.example.guardband.testing.FakeContactPromptPrefs
import com.example.guardband.testing.FakeContactRepository
import com.example.guardband.testing.FakePendingInviteStore
import com.example.guardband.testing.FakePhoneRepository
import com.example.guardband.testing.FakeUserProfileRepository
import com.example.guardband.testing.MainDispatcherRule
import com.example.guardband.ui.mocksender.BandIdentity
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLog

/**
 * The debug mock band's self-heal, against a fake Firebase Auth REST API (an
 * OkHttp interceptor; nothing leaves the JVM) and the real [BandIdentity] and
 * SharedPreferences:
 * - a stored identity Firebase no longer knows is reported as gone, and a new
 *   one replaces it; any other failure keeps the stored identity;
 * - the whole pair step, through [OnboardingViewModel], recovers from
 *   `USER_NOT_FOUND` once with no message, and stops after a second failure.
 *
 * Robolectric, for SharedPreferences, `org.json` and Logcat.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DebugMockBandSourceTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /** Firebase Auth's two endpoints, as the band uses them. */
    private class FakeFirebaseAuth : Interceptor {
        /** The token endpoint's error code for the next refreshes, one each; then success. */
        val refreshErrors = ArrayDeque<String>()

        /** Set: every sign-up is refused with this code. */
        var signUpError: String? = null

        var offline = false
        var signUps = 0
        var refreshes = 0

        override fun intercept(chain: Interceptor.Chain): Response {
            if (offline) throw IOException("Unable to resolve host")
            val request = chain.request()
            val (code, body) = if (request.url.host == "securetoken.googleapis.com") {
                refreshes++
                refreshErrors.removeFirstOrNull()?.let { 400 to error(it) }
                    ?: (200 to """{"id_token":"id-r$refreshes","expires_in":"3600"}""")
            } else {
                signUps++
                signUpError?.let { 400 to error(it) }
                    ?: (200 to """{"idToken":"id-s$signUps","refreshToken":"refresh-s$signUps",
                                   "expiresIn":"3600","localId":"fresh-band-$signUps"}""")
            }
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "Bad Request")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

        private fun error(code: String) = """{"error":{"code":400,"message":"$code","errors":[]}}"""
    }

    private val auth = FakeFirebaseAuth()
    private val client = OkHttpClient.Builder().addInterceptor(auth).build()
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences(BandIdentity.PREFS_NAME, Context.MODE_PRIVATE)
        // A band this phone signed up before the Console was cleaned.
        prefs.edit().putString("uid", "old-band").putString("refresh_token", "refresh-old").commit()
        ShadowLog.clear()
    }

    private fun identity() = BandIdentity(client, apiKey = "test-key", prefs = prefs)

    private fun TestScope.source() = DebugMockBandSource(identity(), io = mainDispatcherRule.dispatcher)

    private val storedId: String? get() = prefs.getString("uid", null)

    // ── The source ───────────────────────────────────────────────────────────

    @Test
    fun `a stored identity that still works is used as it is`() = runTest {
        assertEquals("old-band", source().bandId().getOrNull())
        assertEquals(0, auth.signUps)
    }

    @Test
    fun `USER_NOT_FOUND is reported as gone, and the source does not forget on its own`() = runTest {
        auth.refreshErrors += "USER_NOT_FOUND"

        assertEquals(MockBandError.IdentityGone, source().bandId().exceptionOrNull())
        assertEquals("old-band", storedId)
        assertEquals(0, auth.signUps)
    }

    @Test
    fun `a revoked refresh token counts as gone too`() = runTest {
        for (code in listOf("INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED")) {
            auth.refreshErrors += code
            assertEquals(code, MockBandError.IdentityGone, source().bandId().exceptionOrNull())
        }
    }

    @Test
    fun `other failures keep the stored identity`() = runTest {
        // Anonymous sign-in off, a disabled identity, a quota: refused, but not gone.
        for (code in listOf("OPERATION_NOT_ALLOWED", "USER_DISABLED", "QUOTA_EXCEEDED")) {
            auth.refreshErrors += code
            assertEquals(code, MockBandError.Unavailable, source().bandId().exceptionOrNull())
            assertEquals(code, "old-band", storedId)
            assertEquals("refresh-old", prefs.getString("refresh_token", null))
        }
        auth.offline = true
        assertEquals(MockBandError.Unavailable, source().bandId().exceptionOrNull())
        assertEquals("old-band", storedId)
        assertEquals(0, auth.signUps)
    }

    @Test
    fun `a new band id replaces the stored identity with a different one`() = runTest {
        val id = source().newBandId().getOrNull()

        assertEquals("fresh-band-1", id)
        assertNotEquals("old-band", id)
        assertEquals("fresh-band-1", storedId)
        assertEquals("refresh-s1", prefs.getString("refresh_token", null))
    }

    @Test
    fun `a new band id that cannot sign up is unavailable, never gone`() = runTest {
        auth.signUpError = "OPERATION_NOT_ALLOWED"

        assertEquals(MockBandError.Unavailable, source().newBandId().exceptionOrNull())
    }

    @Test
    fun `the reason goes to Logcat with its code, and never a token`() = runTest {
        auth.refreshErrors += "USER_NOT_FOUND"
        source().bandId()
        auth.signUpError = "OPERATION_NOT_ALLOWED"
        source().newBandId()

        val logged = ShadowLog.getLogsForTag(DebugMockBandSource.TAG).joinToString("\n") { it.msg }
        assertTrue(logged, "USER_NOT_FOUND" in logged)
        assertTrue(logged, "OPERATION_NOT_ALLOWED" in logged)
        assertFalse(logged, "refresh-old" in logged || "test-key" in logged || "old-band" in logged)
    }

    @Test
    fun `an identity replaced by another copy is followed, not served from the old token`() = runTest {
        // Onboarding and the Mock Sender each hold one over the same preferences.
        val onboarding = identity()
        val harness = identity()
        onboarding.idToken()
        harness.forget()
        harness.idToken()

        val refreshesBefore = auth.refreshes
        onboarding.idToken()

        assertEquals("fresh-band-1", onboarding.bandId)
        assertEquals(refreshesBefore + 1, auth.refreshes)
    }

    // ── The pair step, end to end ────────────────────────────────────────────

    private val uid = FakeAuthRepository.DEFAULT_USER.id
    private val profiles = FakeUserProfileRepository().apply {
        recordedConsent[uid] = "1.9"
        roles[uid] = UserRole.WEARER
    }
    private val bands = FakeBandRepository(emptyList()).apply {
        onClaimed = { id ->
            profiles.bands[uid] = id
            profiles.roles[uid] = UserRole.WEARER
        }
    }

    private fun TestScope.pairStep(): Pair<OnboardingViewModel, List<OnboardingEvent>> {
        val vm = OnboardingViewModel(
            mode = OnboardingMode.GATE,
            authRepository = FakeAuthRepository(signedIn = true),
            userProfileRepository = profiles,
            bandRepository = bands,
            circleRepository = FakeCircleRepository(currentUid = uid).apply {
                ownBand = { BandSelection.ownBandOf(bands.bands.value) }
            },
            pendingInvites = FakePendingInviteStore(),
            mockBand = source(),
            contactRepository = FakeContactRepository(),
            contactPrompt = FakeContactPromptPrefs(),
            phoneRepository = FakePhoneRepository(),
            // On and allowed: the alert-notifications offer is not what these test.
            alertPrefs = FakeAlertNotificationPrefs(watchEnabled = true),
            notificationsAllowed = { true }
        )
        val events = mutableListOf<OnboardingEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()
        assertEquals(OnboardingScreen.PAIR_BAND, vm.uiState.value.screen)
        return vm to events
    }

    @Test
    fun `after a Console cleanup, pairing makes a new band and goes on with no message`() = runTest {
        auth.refreshErrors += "USER_NOT_FOUND"
        val (vm, events) = pairStep()

        vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, auth.signUps)
        assertEquals(listOf("fresh-band-1"), bands.claimed)
        assertEquals("fresh-band-1", storedId)
        assertEquals(OnboardingScreen.INVITE, vm.uiState.value.screen)
        assertNull(vm.uiState.value.errorMessage)
        assertTrue(events.none { it is OnboardingEvent.ShowBriefMessage || it is OnboardingEvent.ShowMessage })
    }

    @Test
    fun `when the new band cannot sign up either, one brief message and no loop`() = runTest {
        auth.refreshErrors += "USER_NOT_FOUND"
        auth.signUpError = "OPERATION_NOT_ALLOWED"
        val (vm, events) = pairStep()

        vm.onUseMockBandClicked()
        advanceUntilIdle()

        assertEquals(1, auth.refreshes)
        assertEquals(1, auth.signUps)
        assertTrue(bands.claimed.isEmpty())
        assertEquals(
            listOf(OnboardingEvent.ShowBriefMessage(OnboardingViewModel.MSG_MOCK_BAND_FAILED)),
            events.filterIsInstance<OnboardingEvent.ShowBriefMessage>()
        )
        assertNull(vm.uiState.value.errorMessage)
    }
}
