package com.example.guardband.ui.onboarding

/**
 * What scanning the band's QR code gave ([BandQrScanner]), with no scanner
 * type in it, so [OnboardingViewModel] decides the wording without knowing
 * the library.
 */
sealed interface BandQrScanResult {
    /** A QR code was read; [text] is whatever it held, still to be checked. */
    data class Scanned(val text: String) : BandQrScanResult

    /** Back, or the scanner closed with nothing read: nothing to say. */
    object Cancelled : BandQrScanResult

    /** The camera permission was refused, so nothing could be scanned. */
    object NoCameraPermission : BandQrScanResult
}
