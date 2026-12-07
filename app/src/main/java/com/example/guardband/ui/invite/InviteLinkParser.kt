package com.example.guardband.ui.invite

import com.example.guardband.data.repository.InviteCode
import com.example.guardband.ui.reset.EmailActionLink

/**
 * Pulls the invite code out of a Circle invite link, or refuses it.
 *
 * The link is `https://<hosting host><join path>?c=<code>`, built by
 * [HostedPages.joinLink][com.example.guardband.utils.HostedPages.joinLink].
 * **The parser is the trust boundary**, because an App Link intent filter is a
 * router, not a validator: it re-checks the scheme, host and path through
 * [EmailActionLink.paramsFrom] (the same checks the reset link gets, first
 * occurrence of a repeated parameter winning), then holds the code to
 * [InviteCode.normalize].
 *
 * Takes a `String` and uses `java.net.URI`, so it is a plain JVM test. Fails
 * with a bare null and **never logs**: the URL holds the code, which is a
 * credential for a wearer's location for 24 hours.
 */
internal object InviteLinkParser {

    const val PARAM_CODE = "c"

    /**
     * The code from [url], or null if [url] is not an invite link this app
     * should act on.
     *
     * @param expectedHost compared case-insensitively.
     * @param expectedPath compared exactly, give or take one trailing slash.
     */
    fun codeFrom(url: String, expectedHost: String, expectedPath: String): String? {
        val params = EmailActionLink.paramsFrom(url, expectedHost, expectedPath) ?: return null
        return params[PARAM_CODE]?.let(InviteCode::normalize)
    }
}
