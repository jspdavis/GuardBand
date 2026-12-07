package com.example.guardband.ui.invite

import com.example.guardband.utils.HostedPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The invite link is the trust boundary: an App Link filter routes, it does
 * not validate. Same checks as the reset link (scheme, host, path, first
 * parameter wins), then the code's own format.
 */
class InviteLinkParserTest {

    private val host = "guardband-aae65.web.app"
    private val path = "/join"

    private fun parse(url: String) = InviteLinkParser.codeFrom(url, host, path)

    @Test
    fun `a link the app builds parses back to its code`() {
        val link = HostedPages.joinUrl(host, path, "ABCD2345")

        assertEquals("https://guardband-aae65.web.app/join?c=ABCD2345", link)
        assertEquals("ABCD2345", parse(link))
    }

    @Test
    fun `the code is normalised like typed input`() {
        assertEquals("ABCDEFGH", parse("https://guardband-aae65.web.app/join?c=abcd-efgh"))
    }

    @Test
    fun `a trailing slash and a host in capitals are accepted`() {
        assertEquals("ABCDEFGH", parse("https://GuardBand-aae65.web.app/join/?c=ABCDEFGH"))
    }

    @Test
    fun `other parameters are ignored`() {
        assertEquals("ABCDEFGH", parse("https://guardband-aae65.web.app/join?utm=x&c=ABCDEFGH"))
    }

    @Test
    fun `the first c wins, so an appended one cannot swap the code`() {
        assertEquals("ABCDEFGH", parse("https://guardband-aae65.web.app/join?c=ABCDEFGH&c=ZZZZZZZZ"))
    }

    @Test
    fun `http is refused`() {
        assertNull(parse("http://guardband-aae65.web.app/join?c=ABCDEFGH"))
    }

    @Test
    fun `another host is refused`() {
        assertNull(parse("https://evil.example/join?c=ABCDEFGH"))
        assertNull(parse("https://guardband-aae65.web.app.evil.example/join?c=ABCDEFGH"))
        assertNull(parse("https://guardband-aae65.firebaseapp.com/join?c=ABCDEFGH"))
    }

    @Test
    fun `another path is refused`() {
        assertNull(parse("https://guardband-aae65.web.app/joinx?c=ABCDEFGH"))
        assertNull(parse("https://guardband-aae65.web.app/join/extra?c=ABCDEFGH"))
        assertNull(parse("https://guardband-aae65.web.app/privacy?c=ABCDEFGH"))
    }

    @Test
    fun `no code, or a bad one, is refused`() {
        assertNull(parse("https://guardband-aae65.web.app/join"))
        assertNull(parse("https://guardband-aae65.web.app/join?c="))
        assertNull(parse("https://guardband-aae65.web.app/join?c=ABC234"))
        assertNull(parse("https://guardband-aae65.web.app/join?code=ABCDEFGH"))
        assertNull(parse("https://guardband-aae65.web.app/join?c=ABCD%2FEFG"))
    }

    @Test
    fun `garbage is refused, never thrown`() {
        assertNull(parse("not a url"))
        assertNull(parse("https://guardband-aae65.web.app/join?c=%ZZ"))
        assertNull(parse(""))
    }
}
