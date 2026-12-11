package com.example.guardband.ui.registration

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.view.ContextThemeWrapper
import com.example.guardband.R

/**
 * A screen of signing up: Splash, Welcome, Login, Loading, the consent and
 * verification gates, the email-link screens, the join link's hand-off and
 * the gate mode of onboarding ([com.example.guardband.ui.onboarding.OnboardingGateActivity]).
 * These are always light (2026-12-11): neither the phone's dark mode nor
 * Settings → Display changes them. Everything after sign-up (the Home host,
 * Settings' screens, onboarding opened from a tab) still follows the theme.
 *
 * Two halves, both needed:
 * - [forceLight] sets the Activity's own night mode **before** its base
 *   context is attached, so AppCompat builds the light configuration from the
 *   start. Set any later and AppCompat recreates the Activity, which would set
 *   it again and loop.
 * - `Theme.GuardBand.Registration` in the manifest gives the window a light
 *   background with no night value, because the system draws the starting
 *   window (and Android 12's launch splash) from the phone's own setting,
 *   before any of this code runs.
 */
abstract class RegistrationActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        forceLight(this)
        super.attachBaseContext(newBase)
    }

    companion object {
        /** Call from `attachBaseContext`, before `super`. */
        fun forceLight(activity: AppCompatActivity) {
            activity.delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_NO
        }

        /**
         * [base] in light mode with the app's theme, for inflating one part
         * of a screen that otherwise follows the theme: the Home gate's
         * cover, which sits between sign-up's screens. Its views resolve
         * every colour name to the light value.
         */
        fun lightContext(base: Context): Context =
            ContextThemeWrapper(base, R.style.Theme_GuardBand).apply {
                applyOverrideConfiguration(
                    Configuration().apply {
                        uiMode = Configuration.UI_MODE_NIGHT_NO or
                            (base.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
                    }
                )
            }
    }
}
