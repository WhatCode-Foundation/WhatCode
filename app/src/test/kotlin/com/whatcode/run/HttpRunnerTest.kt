package com.whatcode.run

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpRunnerTest {
    private fun serve(response: String?, block: (String) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use { s ->
                        s.getInputStream().read(ByteArray(4096))
                        if (response == null) Thread.sleep(2000) else s.getOutputStream().write(response.toByteArray())
                    }
                }
            }
            block("http://127.0.0.1:${server.localPort}/")
        }
    }

    private fun get(url: String) = HttpRequest("", "GET", url, emptyList(), "", 0, 0, 0)

    @Test
    fun readsStatusHeadersAndACutBody() {
        serve("HTTP/1.1 404 Not Found\r\nContent-Length: 10\r\nX-A: b\r\nConnection: close\r\n\r\n0123456789") { url ->
            val r = HttpRunner(maxBytes = 4).run(get(url))
            assertEquals(404, r.status)
            assertEquals("0123", String(r.body))
            assertTrue(r.truncated)
            assertTrue(r.headers.contains("X-A" to "b"))
        }
    }

    @Test
    fun aSilentServerTimesOut() {
        serve(null) { url ->
            val e = assertThrows(HttpFailure::class.java) { HttpRunner(timeoutMs = 200).run(get(url)) }
            assertTrue(e.message!!.startsWith("No complete answer"))
        }
    }

    @Test
    fun plainHttpGoesOnlyToThisPhone() {
        assertThrows(HttpFailure::class.java) { HttpRunner.check("http://example.com") }
        assertThrows(HttpFailure::class.java) { HttpRunner.check("file:///etc/hosts") }
        assertEquals("https", HttpRunner.check("example.com/a").protocol)
        assertEquals("127.0.0.1", HttpRunner.check("http://127.0.0.1:1/").host)
    }
}
