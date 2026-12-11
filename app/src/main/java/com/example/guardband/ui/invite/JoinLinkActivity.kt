package com.example.guardband.ui.invite

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.example.guardband.ui.registration.RegistrationActivity
import com.example.guardband.ui.splash.SplashActivity
import kotlinx.coroutines.launch

/**
 * The `/join` App Link's landing (2026-12-06). **Exported**, like
 * `ResetPasswordActivity`: the intent filter is the way in, so the
 * ViewModel's parser is the check ([JoinLinkViewModel]). No layout: it holds
 * the code and hands over to Splash, which signs in and runs the gates; the
 * Home gate then offers the code (or onboarding's join step shows it).
 */
class JoinLinkActivity : RegistrationActivity() {

    private val viewModel: JoinLinkViewModel by viewModels { JoinLinkViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect { event ->
                    if (event == JoinLinkEvent.InvalidLink) {
                        Toast.makeText(this@JoinLinkActivity, R.string.toast_join_link_invalid, Toast.LENGTH_LONG).show()
                    }
                    continueIntoApp()
                }
            }
        }
        viewModel.onLinkOpened(intent?.dataString)
    }

    /** A fresh task through Splash, so every gate runs before anything is offered. */
    private fun continueIntoApp() {
        startActivity(
            Intent(this, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
        )
        finish()
    }
}
