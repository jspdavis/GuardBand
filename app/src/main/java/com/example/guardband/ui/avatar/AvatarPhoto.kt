package com.example.guardband.ui.avatar

import com.example.guardband.data.model.SignInProvider
import com.example.guardband.data.model.User
import java.net.URI
import java.net.URISyntaxException

/**
 * Which photo, if any, the Device tab's avatar and the band's marker on
 * Track load. Pure, so it is
 * unit-testable. [AvatarImage] puts the result on screen.
 *
 * Null means "keep the default icon", and the screen then makes no request at
 * all. Three rules, each a reason to return null:
 *
 *  - **Only a Google account counts.** An email/password account keeps the
 *    default icon even if its session somehow carries a photo link. The
 *    provider comes from [SignInProvider], which the repository reads off
 *    `providerData` (`"google.com"`), never from the URL's host.
 *  - **No link, no photo.** A null or blank `photoUrl`.
 *  - **`https` only.** Anything else, or anything that does not parse as a
 *    URL with a host, is refused rather than handed to the image loader.
 *
 * Takes `java.net.URI` rather than `android.net.Uri`, as
 * [ResetLinkParser][com.example.guardband.ui.reset.ResetLinkParser] does, so
 * the tests run on the plain JVM.
 */
internal object AvatarPhoto {

    /**
     * The pixel size requested from Google: 3x the old Profile tab's 96dp
     * avatar, so it is sharp on an xxhdpi screen without downloading a
     * full-size photo. The Device tab's header and the band's marker ask for
     * the same link, so the photo is downloaded once and each decodes it to
     * its own size. Changing it splits that cache.
     */
    const val SIZE_PX = 288

    /**
     * Google's size-and-crop suffix, `=s96-c`, at the very end of the link.
     * Only this exact shape is rewritten; any other link is loaded unchanged.
     */
    private val SIZE_SUFFIX = Regex("=s\\d+-c$")

    fun urlFor(user: User?, providers: Set<SignInProvider>): String? {
        if (SignInProvider.GOOGLE !in providers) return null
        return vettedUrl(user?.photoUrl)
    }

    /**
     * Validates and normalises a stored profile photo URL (e.g. from
     * `users/{uid}/photoUrl`) without requiring the remote user's
     * [SignInProvider] set. Refuses blank or non-`https` URLs.
     */
    fun vettedUrl(rawUrl: String?): String? {
        val url = rawUrl?.takeUnless { it.isBlank() } ?: return null
        if (!isHttps(url)) return null
        return SIZE_SUFFIX.replace(url, "=s$SIZE_PX-c")
    }

    private fun isHttps(url: String): Boolean = try {
        val uri = URI(url)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    } catch (e: URISyntaxException) {
        false
    }
}
