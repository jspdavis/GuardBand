package com.example.guardband.ui.contacts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.repository.ShareTokenRepository
import com.example.guardband.utils.HostedPages
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Live tracking link card on Safety → Contacts (feature/web-share,
 * 2026-12-12; docs/web-share.md §8).
 *
 * The wearer's band's share token through [ShareTokenRepository], which
 * writes one first if the band has none (so the card is a third way the
 * token gets made, after pairing and the Home gate). The link is
 * [HostedPages.liveLink]'s: the base URL is declared once, in
 * `app/build.gradle.kts`.
 *
 * **Read each time the tab is shown** ([onShown]), because the band can
 * change under it (Device → Switch to a new band). A refresh keeps a link
 * already shown while it reads, and keeps it if the read fails: a token
 * never changes for a band, so the one on screen is still right unless the
 * band changed, and the next read corrects that.
 *
 * **Only for an account that wears a band.** No band (a guardian, or not
 * paired yet) is [TrackingLink.Hidden]: guardians see the incident in the
 * app, and forwarding a permanent link is the wearer's call. The rules let
 * only the band and its owner read the token.
 *
 * Nothing here logs; the token is a credential.
 */
class TrackingLinkViewModel(
    private val shareTokens: ShareTokenRepository,
    private val linkOf: (String) -> String = HostedPages::liveLink
) : ViewModel() {

    private val _uiState = MutableStateFlow(TrackingLinkUiState())
    val uiState: StateFlow<TrackingLinkUiState> = _uiState.asStateFlow()

    private val _events = Channel<TrackingLinkEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var loading: Job? = null

    /** The tab is on screen: read the link, unless a read is already under way. */
    fun onShown() {
        if (loading?.isActive == true) return
        load()
    }

    /** Retry on the failed card: shows the spinner state, then reads again. */
    fun onRetryClicked() {
        if (loading?.isActive == true) return
        _uiState.update { it.copy(link = TrackingLink.Loading) }
        load()
    }

    fun onShareClicked() {
        val ready = _uiState.value.link as? TrackingLink.Ready ?: return
        _events.trySend(TrackingLinkEvent.Share(MSG_SHARE_TEXT.format(ready.url)))
    }

    fun onCopyClicked() {
        val ready = _uiState.value.link as? TrackingLink.Ready ?: return
        _events.trySend(TrackingLinkEvent.Copy(ready.url))
    }

    private fun load() {
        loading = viewModelScope.launch {
            val result = shareTokens.ensureShareToken()
            _uiState.update { state ->
                val link = result.fold(
                    onSuccess = { token -> if (token == null) TrackingLink.Hidden else TrackingLink.Ready(linkOf(token)) },
                    // A refresh that fails keeps the link it had.
                    onFailure = { if (state.link is TrackingLink.Ready) state.link else TrackingLink.Failed }
                )
                state.copy(link = link)
            }
        }
    }

    companion object {
        /** The share sheet's text; `%s` is the link. */
        const val MSG_SHARE_TEXT =
            "My GuardBand live tracking link. It shows where I am only during an emergency: %s"

        val Factory = viewModelFactory {
            initializer { TrackingLinkViewModel(RepositoryProvider.shareTokenRepository) }
        }
    }
}
