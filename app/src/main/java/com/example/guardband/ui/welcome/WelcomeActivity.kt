package com.example.guardband.ui.welcome

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.example.guardband.ui.login.LoginActivity
import com.example.guardband.ui.registration.RegistrationActivity
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

/**
 * Welcome, shown once on a fresh install, after Splash and before Login
 * (Stitch mockup, 2026-12-10). Get started goes to Login and finishes this
 * screen, so Back from Login exits rather than returning here.
 *
 * View IDs (activity_welcome.xml):
 * - `welcome_illustration`: the picture at the top ([WelcomeIllustrationView], decorative)
 * - `tv_welcome_map_credit`: the map picture's OpenStreetMap credit
 * - `tv_welcome_title`, `tv_welcome_subtitle`
 * - `btn_welcome_get_started`
 */
class WelcomeActivity : RegistrationActivity() {

    private val viewModel: WelcomeViewModel by viewModels { WelcomeViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_welcome)

        findViewById<MaterialButton>(R.id.btn_welcome_get_started).setOnClickListener {
            viewModel.onGetStartedClicked()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect { event ->
                    when (event) {
                        WelcomeEvent.NavigateToLogin -> {
                            startActivity(Intent(this@WelcomeActivity, LoginActivity::class.java))
                            finish()
                        }
                    }
                }
            }
        }
    }
}
