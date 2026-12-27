package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import com.whatcode.hosting.HostResponse
import com.whatcode.remote.SecretLock
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class LocalServersTest {

    private class Values : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private object Plain : SecretLock {
        override fun lock(plain: ByteArray) = String(plain, Charsets.UTF_8)
        override fun open(locked: String) = locked.toByteArray(Charsets.UTF_8)
    }

    private fun answering(status: Int, body: String) = HostHttp { HostResponse(status, body) }

    private val address = LocalServers.address(8080)

    @Test
    fun plainHttpIsOnlyForThisPhone() {
        assertTrue(Endpoint.parse("http://127.0.0.1:8080/v1")!!.local)
        assertTrue(Endpoint.parse("http://LocalHost:11434/v1")!!.local)
        assertFalse(Endpoint.parse("https://localhost/v1")!!.local)
        for (bad in listOf(
            "http://192.168.1.2:8080", "http://127.0.0.1.example.org", "http://localhost.example.org", "http://0.0.0.0:80",
            "http://127.0.0.2", "http://[::1]:80", "http://a@127.0.0.1", "http://127.0.0.1:0", "http://127.0.0.1:70000",
        )) assertNull(bad, Endpoint.parse(bad))
    }

    @Test
    fun aLocalServerNeedsNoKeyAndGetsNone() {
        val s = AssistantSettings(Values(), Values(), Plain)
        s.enabled = true
        s.address = "https://h.org/v1"
        s.setKey("secret")
        s.useLocal(address, "tiny")
        assertNull(s.missing())
        assertNull(s.key())
        assertFalse(s.setKey("other"))
        assertEquals(LocalServers.LOCAL_CHARS, s.maxChars)
        var sent: HostRequest? = null
        AssistantClient(s) {
            sent = it
            HostResponse(200, """{"choices":[{"message":{"content":"hi"}}]}""")
        }.ask(Prepared("t", listOf(ChatMessage("user", "u"))))
        assertNull(sent!!.headers["Authorization"])
        s.address = "https://h.org/v1"
        assertEquals("secret", s.key())
    }

    @Test
    fun anImportedLocalAddressMustBeChosenOnThePhone() {
        val values = Values()
        val s = AssistantSettings(values, Values(), Plain)
        s.enabled = true
        s.model = "m"
        values.put(AssistantSettings.ENDPOINT, address)
        assertNotNull(s.missing())
        s.address = address
        assertNull(s.missing())
        values.put(AssistantSettings.ENDPOINT, LocalServers.address(9999))
        assertNotNull(s.missing())
    }

    @Test
    fun aStoppedServerIsNamed() {
        val s = AssistantSettings(Values(), Values(), Plain)
        s.enabled = true
        s.useLocal(address, "m")
        try {
            AssistantClient(s) { throw ConnectException("refused") }.ask(Prepared("t", emptyList()))
            throw AssertionError("answered")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("127.0.0.1:8080"))
        }
    }

    @Test
    fun modelsAreReadFromTheList() {
        val http = answering(200, """{"object":"list","data":[{"id":"nomic-embed"},{"id":"llama3.2:3b"},{"id":"/m/My Model.gguf"}]}""")
        assertEquals(listOf("llama3.2:3b", "MyModel.gguf", "nomic-embed"), LocalServers.probe(http, address)!!.models)
    }

    @Test
    fun loadingEmptyAndOtherServersAreToldApart() {
        assertTrue(LocalServers.probe(answering(503, """{"error":{"message":"Loading model"}}"""), address)!!.loading)
        assertTrue(LocalServers.probe(answering(200, """{"object":"list","data":null}"""), address)!!.models.isEmpty())
        assertNull(LocalServers.probe(answering(200, "<html></html>"), address))
        assertNull(LocalServers.probe(answering(200, """{"ok":true}"""), address))
        assertNull(LocalServers.probe(answering(404, "{}"), address))
        assertNull(LocalServers.probe({ throw IOException("no") }, address))
    }

    @Test
    fun aScanKeepsTheOrderOfThePorts() {
        val found = LocalServers.scan({
            HostHttp { if (":2/" in it.url) throw IOException("no") else HostResponse(200, """{"object":"list","data":[]}""") }
        }, listOf(3, 2, 1))
        assertEquals(listOf(LocalServers.address(3), LocalServers.address(1)), found.map { it.address })
    }
}
