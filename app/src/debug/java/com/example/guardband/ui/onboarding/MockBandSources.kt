package com.example.guardband.ui.onboarding

import android.content.Context
import com.example.guardband.data.FirebaseProvider
import com.example.guardband.ui.mocksender.BandIdentity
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

    fun create(context: Context): MockBandSource? = DebugMockBandSource(context.applicationContext)
}

private class DebugMockBandSource(context: Context) : MockBandSource {

    private val identity = BandIdentity(
        client = OkHttpClient(),
        apiKey = FirebaseProvider.auth.app.options.apiKey,
        prefs = context.getSharedPreferences(BandIdentity.PREFS_NAME, Context.MODE_PRIVATE)
    )

    /** Signs the band in (or up), so the id exists in Firebase Auth before it is claimed. */
    override suspend fun bandId(): Result<String> = withContext(Dispatchers.IO) {
        try {
            identity.idToken()
            Result.success(identity.bandId ?: throw IOException("No band id"))
        } catch (e: IOException) {
            Result.failure(e)
        }
    }
}
