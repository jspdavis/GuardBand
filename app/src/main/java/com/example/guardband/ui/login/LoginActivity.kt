package com.example.guardband.ui.login

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.guardband.R
import com.example.guardband.ui.auth.GoogleIdTokenProvider
import com.example.guardband.ui.auth.GoogleIdTokenResult
import com.example.guardband.ui.loading.LoadingActivity
import com.example.guardband.ui.signup.SignUpContactsActivity
import kotlinx.coroutines.launch

/**
 * Login screen: Google is the only way in.
 *
 * View ids: iv_login_illustration, tv_login_title, tv_login_subtitle,
 * login_google_button.
 *
 * Google sign-in: the chooser needs an Activity, so [GoogleIdTokenProvider]
 * runs here and the ViewModel only ever receives the token string or a
 * [GoogleIdTokenResult].
 *
 * Flow:
 *   Login  →  (Google, returning user)  →  LoadingActivity  →  HomeActivity
 *   Login  →  (Google, first-time user) →  SignUpContactsActivity (complete profile)
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var btnGoogle: Button

    private val viewModel: LoginViewModel by viewModels { LoginViewModel.Factory }
    private val googleIdTokenProvider by lazy { GoogleIdTokenProvider(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        btnGoogle = findViewById(R.id.login_google_button)

        btnGoogle.setOnClickListener { viewModel.onGoogleSignInClicked() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect(::handleEvent)
            }
        }
    }

    private fun render(state: LoginUiState) {
        // Disabled while signing in, so a second attempt cannot start. That
        // is the only busy signal: the design has no spinner.
        btnGoogle.isEnabled = !state.isGoogleLoading
    }

    private fun handleEvent(event: LoginEvent) {
        when (event) {
            is LoginEvent.ShowMessage ->
                Toast.makeText(this, event.text, Toast.LENGTH_SHORT).show()

            LoginEvent.NavigateToLoadingHome -> {
                startActivity(
                    Intent(this, LoadingActivity::class.java).apply {
                        putExtra(LoadingActivity.EXTRA_DESTINATION, LoadingActivity.DEST_HOME)
                    }
                )
                finish()
            }

            is LoginEvent.NavigateToCompleteProfile ->
                startActivity(
                    Intent(this, SignUpContactsActivity::class.java).apply {
                        putExtra(SignUpContactsActivity.EXTRA_NAME, event.name)
                        putExtra(SignUpContactsActivity.EXTRA_EMAIL, event.email)
                        putExtra(SignUpContactsActivity.EXTRA_COMPLETE_PROFILE, true)
                    }
                )

            LoginEvent.RequestGoogleIdToken -> requestGoogleIdToken()
        }
    }

    /**
     * Opens the Google account chooser and forwards the outcome.
     *
     * Runs in [lifecycleScope], so leaving the screen cancels the request; the
     * provider rethrows the cancellation rather than reporting a failure.
     */
    private fun requestGoogleIdToken() {
        lifecycleScope.launch {
            when (val result = googleIdTokenProvider.requestIdToken()) {
                is GoogleIdTokenResult.Success -> viewModel.onGoogleIdToken(result.idToken)
                else -> viewModel.onGoogleError(result)
            }
        }
    }
}
