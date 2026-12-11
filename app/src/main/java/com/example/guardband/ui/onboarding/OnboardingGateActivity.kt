package com.example.guardband.ui.onboarding

import android.content.Context
import com.example.guardband.ui.registration.RegistrationActivity

/**
 * Onboarding's gate mode, the last part of signing up, which the Home gate
 * opens: the same screen as [OnboardingActivity], always light like the
 * rest of sign-up ([RegistrationActivity]). Its own class because the light
 * mode has to be set before the Intent can be read.
 */
class OnboardingGateActivity : OnboardingActivity() {

    override fun attachBaseContext(newBase: Context) {
        RegistrationActivity.forceLight(this)
        super.attachBaseContext(newBase)
    }
}
