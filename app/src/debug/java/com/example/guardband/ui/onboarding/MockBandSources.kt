package com.example.guardband.ui.onboarding

import android.content.Context
import android.util.Log
import com.example.guardband.data.FirebaseProvider
import com.example.guardband.ui.mocksender.BandAuthException
import com.example.guardband.ui.mocksender.BandAuthReplies
import com.example.guardband.ui.mocksender.BandIdentity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Debug build: the Mock Sender's band on this phone. Same SharedPreferences
 * as the harness ([BandIdentity.PREFS_NAME]), so the id paired here is the
 * id the harness writes under. Release builds have their own copy of this
 * object, which returns null (`app/src/release`).
 */
object MockBandSources {

    fun create(context: Context): MockBandSource? = DebugMockBandSource(
        BandIdentity(
            client = OkHttpClient(),
            apiKey = FirebaseProvider.auth.app.options.apiKey,
            prefs = context.applicationContext
                .getSharedPreferences(BandIdentity.PREFS_NAME, Context.MODE_PRIVATE)
        )
    )
}

/**
 * Signs the band in (or up), so the id exists in Firebase Auth before it is
 * claimed, and sorts a failure into [MockBandError]: the screen shows no
 * reason, so the full one goes to Logcat under [TAG] (the step, the HTTP
 * status, Firebase's code; never a token, a URL or the band id). The Mock
 * Sender still shows it in its status line when it signs in itself.
 *
 * It never forgets the stored identity on its own; only [newBandId] does,
 * when [OnboardingViewModel] asks.
 */
internal class DebugMockBandSource(
    private val identity: BandIdentity,
    /** Blocking REST calls; a test passes its own dispatcher. */
    private val io: CoroutineDispatcher = Dispatchers.IO
) : MockBandSource {

    override suspend fun bandId(): Result<String> = withContext(io) { signIn() }

    override suspend fun newBandId(): Result<String> = withContext(io) {
        identity.forget()
        // A brand-new identity cannot be "gone": any failure here is the
        // connection or the project's settings.
        signIn().recoverCatching { throw MockBandError.Unavailable }
    }

    private fun signIn(): Result<String> = try {
        identity.idToken()
        Result.success(identity.bandId ?: throw IOException("Creating the band id: no id in the reply"))
    } catch (e: IOException) {
        val gone = BandAuthReplies.isIdentityGone((e as? BandAuthException)?.code)
        if (gone) {
            Log.i(TAG, "Stored band identity no longer exists; onboarding makes a new one. ${e.message}")
        } else {
            Log.w(TAG, "Mock band sign-in failed: ${e.message ?: e.javaClass.simpleName}")
        }
        Result.failure(if (gone) MockBandError.IdentityGone else MockBandError.Unavailable)
    }

    companion object {
        /** `adb logcat -s MockBand`: why the mock band could not sign in. */
        const val TAG = "MockBand"
    }
}
