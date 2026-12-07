package com.example.guardband.ui.invite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.guardband.BuildConfig
import com.example.guardband.data.RepositoryProvider
import com.example.guardband.data.repository.PendingInviteStore
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** What [JoinLinkActivity] does next. */
sealed interface JoinLinkEvent {
    /** Into the app the usual way (Splash): sign-in, the gates, then the waiting code. */
    object Continue : JoinLinkEvent

    /** Not an invite this app accepts: say so, then continue into the app anyway. */
    object InvalidLink : JoinLinkEvent
}

/**
 * A tapped `https://<hosting host>/join?c=<code>` link. **The parser is the
 * trust boundary** ([InviteLinkParser]), because the intent filter only
 * routes: a code that passes is held in [PendingInviteStore] and nothing
 * else happens here. Joining needs a signed-in, consented, set-up account,
 * and takes a tap on Join; a link never joins anyone by itself.
 *
 * The URL holds a live code: never logged, never put in an extra.
 */
class JoinLinkViewModel(
    private val pendingInvites: PendingInviteStore,
    private val host: String = BuildConfig.HOSTING_HOST,
    private val path: String = BuildConfig.JOIN_PATH,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private val _events = Channel<JoinLinkEvent>(Channel.BUFFERED)
    val events: Flow<JoinLinkEvent> = _events.receiveAsFlow()

    private var handled = false

    /** [url] is the Intent's data, or null. Handled once per ViewModel, so a rotation is not a second link. */
    fun onLinkOpened(url: String?) {
        if (handled) return
        handled = true
        val code = url?.let { InviteLinkParser.codeFrom(it, host, path) }
        if (code == null) {
            _events.trySend(JoinLinkEvent.InvalidLink)
        } else {
            pendingInvites.save(code, clock())
            _events.trySend(JoinLinkEvent.Continue)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { JoinLinkViewModel(RepositoryProvider.pendingInviteStore) }
        }
    }
}
