package com.whatcode.run

import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom

/** The rules of Share on LAN: which address other devices use, and what is written for them. No Android here (unit tested). */
object LanShare {

    class Card(val name: String, val up: Boolean, val addresses: List<InetAddress>)

    /**
     * The network cards that lead to a local network, best first: Wi-Fi, the phone's own hotspot, tethering and
     * cable. Mobile data and VPNs are left out, also when they use private addresses.
     */
    private val LOCAL = listOf("wlan", "swlan", "softap", "ap", "rndis", "ncm", "usb", "bt-pan", "eth")

    fun pick(cards: List<Card>): InetAddress? = cards.filter { it.up }
        .mapNotNull { card ->
            val rank = LOCAL.indexOfFirst { card.name.startsWith(it) }
            val address = card.addresses.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            if (rank < 0 || address == null) null else rank to address
        }
        .minByOrNull { it.first }?.second

    fun cards(): List<Card> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().map {
            Card(it.name, runCatching { it.isUp }.getOrDefault(false), it.inetAddresses.toList())
        }
    } catch (_: IOException) {
        emptyList()
    }

    fun newToken(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** The address to give out for [page] of the shared folder. A page whose address would not fit a QR code is left off. */
    fun url(host: String, port: Int, page: String, token: String): String {
        val path = page.split('/').filter { it.isNotEmpty() }.joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val start = "http://$host:$port/"
        val end = "?${StaticServer.QUERY}=$token"
        val full = start + path + end
        return if (full.length <= QrCode.MAX_BYTES) full else start + end
    }

    /** True when something accepts a connection there. Not for the main thread. */
    fun accepts(host: String, port: Int, timeoutMs: Int = 600): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        true
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    /** What can be said about a program's server that runs in the terminal. */
    enum class DevServer { NOT_RUNNING, THIS_PHONE_ONLY, ON_NETWORK }

    fun devServer(port: Int, lanHost: String?, accepts: (String, Int) -> Boolean): DevServer = when {
        lanHost != null && accepts(lanHost, port) -> DevServer.ON_NETWORK
        accepts("127.0.0.1", port) || accepts("::1", port) -> DevServer.THIS_PHONE_ONLY
        else -> DevServer.NOT_RUNNING
    }
}

/**
 * The preview pages that are open and the one that is shared, if any. A share is a second server beside the preview's
 * own, made only when the person asks and closed when they stop it or when the preview ends.
 */
object PreviewShare {

    class Preview(val id: Int, val root: File, val page: String)

    class Share(val previewId: Int, val folder: File, val host: InetAddress, val url: String, val server: StaticServer)

    private val previews = ArrayList<Preview>()
    private var numbers = 0

    var share: Share? = null
        @Synchronized get
        private set

    /** The preview opened last, which is the one that would be shared. */
    @Synchronized fun current(): Preview? = previews.lastOrNull()

    /** Notes an open preview until the returned function is called, which also stops sharing it. */
    @Synchronized fun add(root: File, page: String): () -> Unit {
        val preview = Preview(++numbers, root, page)
        previews.add(preview)
        return { remove(preview) }
    }

    @Synchronized private fun remove(preview: Preview) {
        previews.remove(preview)
        if (share?.previewId == preview.id) stop()
    }

    /** Shares the current preview on [host]. Null when there is no preview; throws when the port cannot be opened. */
    @Synchronized @Throws(IOException::class)
    fun start(host: InetAddress): Share? {
        val preview = current() ?: return null
        stop()
        val token = LanShare.newToken()
        val server = StaticServer(preview.root, token, host)
        val url = LanShare.url(host.hostAddress.orEmpty(), server.port, preview.page, token)
        return Share(preview.id, preview.root, host, url, server).also { share = it }
    }

    @Synchronized fun stop() {
        share?.server?.close()
        share = null
    }

    /** Stops sharing when the phone no longer has the shared address, after it left that network. */
    @Synchronized fun dropIfMoved(cards: List<LanShare.Card>) {
        val now = share ?: return
        if (cards.none { card -> card.up && now.host in card.addresses }) stop()
    }
}
