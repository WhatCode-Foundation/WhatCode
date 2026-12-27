package com.whatcode.run

import com.whatcode.assistant.ActionKind
import com.whatcode.assistant.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class LanShareTest {

    @get:Rule val temp = TemporaryFolder()

    private val here = InetAddress.getByName("127.0.0.1")

    private fun card(name: String, address: String, up: Boolean = true) =
        LanShare.Card(name, up, listOf(InetAddress.getByName(address)))

    private fun site(): File = temp.newFolder().apply {
        File(this, "index.html").writeText("home")
        File(this, ".env").writeText("SECRET=1")
        File(this, "http-client.private.env.json").writeText("{}")
        File(this, "server.pem").writeText("key")
        File(this, ".git").mkdir()
        File(this, ".git/config").writeText("url")
    }

    private fun get(url: String, cookie: String? = null): Triple<Int, String, String?> {
        val c = URL(url).openConnection() as HttpURLConnection
        if (cookie != null) c.setRequestProperty("Cookie", cookie)
        return try {
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
            Triple(code, body, c.getHeaderField("Set-Cookie"))
        } finally {
            c.disconnect()
        }
    }

    @Test
    fun wifiAndHotspotAreUsedButNotMobileDataOrVpn() {
        assertNull(LanShare.pick(listOf(card("rmnet0", "10.1.2.3"), card("tun0", "10.8.0.2"), card("lo", "127.0.0.1"))))
        assertNull(LanShare.pick(listOf(card("wlan0", "192.168.1.2", up = false), card("wlan1", "8.8.8.8"))))
        val cards = listOf(card("eth0", "172.16.0.4"), card("wlan0", "192.168.1.2"))
        assertEquals("192.168.1.2", LanShare.pick(cards)?.hostAddress)
    }

    @Test
    fun theAddressCarriesThePageAndTheToken() {
        assertEquals("http://192.168.1.2:4000/my%20pages/a.html?wc_token=ab", LanShare.url("192.168.1.2", 4000, "my pages/a.html", "ab"))
        assertEquals("http://192.168.1.2:4000/?wc_token=ab", LanShare.url("192.168.1.2", 4000, "a".repeat(300), "ab"))
        assertEquals(32, LanShare.newToken().length)
        assertNotEquals(LanShare.newToken(), LanShare.newToken())
    }

    @Test
    fun aSharedServerNeedsTheTokenAndKeepsSecretsBack() {
        StaticServer(site(), "abc", here).use { s ->
            val base = "http://127.0.0.1:${s.port}"
            assertEquals(403, get("$base/").first)
            assertEquals(403, get("$base/?wc_token=wrong").first)
            val first = get("$base/?wc_token=abc")
            assertEquals("home", first.second)
            assertTrue(first.third.orEmpty().startsWith("wc_run=abc;"))
            assertEquals(200, get("$base/index.html", "wc_run=abc").first)
            for (path in listOf(".env", ".git/config", "http-client.private.env.json", "server.pem", "%2Eenv")) {
                assertEquals(path, 404, get("$base/$path", "wc_run=abc").first)
            }
        }
    }

    @Test
    fun aPreviewOnThisPhoneIgnoresATokenInTheAddress() {
        StaticServer(site(), "abc").use { s ->
            assertEquals(403, get("http://127.0.0.1:${s.port}/?wc_token=abc").first)
        }
    }

    @Test
    fun sharingEndsWithThePreview() {
        val close = PreviewShare.add(site(), "index.html")
        val share = PreviewShare.start(here)!!
        assertEquals("home", get(share.url).second)
        close()
        assertNull(PreviewShare.share)
        assertNull(PreviewShare.current())
        assertFalse(LanShare.accepts("127.0.0.1", share.server.port))
    }

    @Test
    fun sharingEndsWhenThePhoneLeavesTheNetwork() {
        val close = PreviewShare.add(site(), "")
        PreviewShare.start(here)
        PreviewShare.dropIfMoved(listOf(card("wlan0", "127.0.0.1")))
        assertTrue(PreviewShare.share != null)
        PreviewShare.dropIfMoved(emptyList())
        assertNull(PreviewShare.share)
        close()
    }

    @Test
    fun aDevServerIsToldApartByWhereItListens() {
        val lan = "192.168.1.2"
        assertEquals(LanShare.DevServer.ON_NETWORK, LanShare.devServer(3000, lan) { _, _ -> true })
        assertEquals(LanShare.DevServer.THIS_PHONE_ONLY, LanShare.devServer(3000, lan) { host, _ -> host != lan })
        assertEquals(LanShare.DevServer.NOT_RUNNING, LanShare.devServer(3000, lan) { _, _ -> false })
    }

    @Test
    fun theAssistantMustAskBeforeOpeningSharing() {
        assertEquals(ActionKind.SENSITIVE, Risk.appCommand("app.sharelan"))
    }
}
