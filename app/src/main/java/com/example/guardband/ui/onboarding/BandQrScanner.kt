package com.example.guardband.ui.onboarding

import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.StringRes
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanIntentResult
import com.journeyapps.barcodescanner.ScanOptions

/**
 * Scans the band's QR code (the band id, 2026-12-16): **the only class in
 * the app that touches ZXing** (zxing-android-embedded), as
 * `ui/auth/GoogleIdTokenProvider` is for Credential Manager.
 *
 * The code is decoded on the phone and nothing is sent anywhere. Google's
 * code scanner was turned down for that reason: ML Kit sends Google usage
 * analytics, and the Privacy Notice says the app has none.
 *
 * The camera permission is the library's to ask: its scanning screen asks
 * when it opens, so it is asked only when the wearer taps Scan, never at
 * launch. A refusal comes back as [BandQrScanResult.NoCameraPermission].
 * The scanning screen is locked to portrait, like every Activity in the
 * app (its manifest entry is overridden in the app's manifest).
 *
 * Register it before the Activity starts, as the Activity Result API
 * requires. What it read is never logged: it is a band id.
 */
class BandQrScanner(
    private val activity: ComponentActivity,
    @StringRes private val prompt: Int,
    onResult: (BandQrScanResult) -> Unit
) {

    private val launcher: ActivityResultLauncher<ScanOptions> =
        activity.registerForActivityResult(ScanContract()) { result -> onResult(resultOf(result)) }

    fun scan() {
        launcher.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(activity.getString(prompt))
                .setBeepEnabled(false)
                .setOrientationLocked(true)
        )
    }

    private fun resultOf(result: ScanIntentResult): BandQrScanResult {
        val contents = result.contents
        return when {
            contents != null -> BandQrScanResult.Scanned(contents)
            result.originalIntent?.hasExtra(Intents.Scan.MISSING_CAMERA_PERMISSION) == true ->
                BandQrScanResult.NoCameraPermission
            else -> BandQrScanResult.Cancelled
        }
    }
}
