package com.example.guardband.utils

import com.example.guardband.BuildConfig

/**
 * The URLs of the static pages served from the project's Firebase Hosting
 * domain.
 *
 * **The host is `BuildConfig.HOSTING_HOST`.** The password-reset App Link is on
 * a different host, Firebase's own `firebaseapp.com` handler, so it is not
 * built here. The host and paths are declared once in `app/build.gradle.kts`;
 * nothing else in the app may spell out a URL on that domain. See
 * `docs/privacy-and-consent.md` and `docs/auth.md`.
 *
 * Both pages are deliberately **outside** the app. Someone who has uninstalled
 * GuardBand, or who never had it, still needs to be able to read the notice and
 * find out how to get their data removed, so neither may be an in-app screen
 * only.
 *
 * [url] is pure and takes its host, so it is unit-testable and so a test can
 * check the joining rules without depending on `BuildConfig`.
 */
internal object HostedPages {

    /** The Privacy Notice. Linked from sign-up's consent step and from Settings. */
    val privacyNotice: String
        get() = url(BuildConfig.HOSTING_HOST, BuildConfig.PRIVACY_PATH)

    /**
     * "How to delete your account". Public because the in-app route needs a
     * working sign-in, and someone locked out needs the manual one.
     */
    val deleteAccount: String
        get() = url(BuildConfig.HOSTING_HOST, BuildConfig.DELETE_ACCOUNT_PATH)

    /**
     * The link a wearer shares to invite someone into a Circle. Opens the join
     * screen through an App Link where the app is installed, and a static page
     * that says how to get it where it is not. The code is a credential for 24
     * hours: the link is handed to the share sheet and never logged.
     */
    fun joinLink(code: String): String = joinUrl(BuildConfig.HOSTING_HOST, BuildConfig.JOIN_PATH, code)

    /**
     * A band's tracking link (feature/web-share, docs/web-share.md): its live
     * incident page, with the share token in the fragment. The fragment is
     * never sent to a server, so the token reaches no log and no Referer.
     * **The token is a credential**: the link goes to the screen, the
     * clipboard and the share sheet, never to Logcat.
     */
    fun liveLink(token: String): String = liveUrl(BuildConfig.HOSTING_HOST, BuildConfig.LIVE_PATH, token)

    /** [url] plus `#<token>`; pure, for the tests. A token is base64url only, so it needs no escaping. */
    fun liveUrl(host: String, path: String, token: String): String = "${url(host, path)}#$token"

    /** [url] plus `?c=<code>`; pure, for the tests. The code is [A-Z2-9] only, so it needs no escaping. */
    fun joinUrl(host: String, path: String, code: String): String = "${url(host, path)}?c=$code"

    /**
     * `https://host/path`, with the slashes sorted out.
     *
     * Forgiving about the join rather than demanding one exact spelling of
     * each constant: a host that picked up a trailing slash or a path that
     * lost its leading one are both edits somebody will make in the build
     * file, and neither should produce a URL that 404s. A scheme already on
     * [host] is dropped, since the result always uses `https`.
     *
     * @return the URL, or just `https://host` when [path] is blank or `/`.
     */
    fun url(host: String, path: String): String {
        val bareHost = host
            .removePrefix("https://")
            .removePrefix("http://")
            .trim()
            .trimEnd('/')

        val barePath = path.trim().trim('/')
        return if (barePath.isEmpty()) "https://$bareHost" else "https://$bareHost/$barePath"
    }
}
