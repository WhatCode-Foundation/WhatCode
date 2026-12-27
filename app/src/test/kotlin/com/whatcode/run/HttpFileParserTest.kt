package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HttpFileParserTest {
    private val file = """
        # A comment
        GET https://{{host}}/items
          ?page=1
        Accept: application/json

        ### Make one
        POST https://{{host}}/items HTTP/1.1
        Content-Type: application/json
        Authorization: Bearer {{ token }}

        {"name": "a"}

        ###
        https://example.com
    """.trimIndent()

    @Test
    fun readsRequestsHeadersAndBodies() {
        val all = HttpFileParser.parse(file)
        assertEquals(listOf("GET", "POST", "GET"), all.map { it.method })
        assertEquals("https://{{host}}/items?page=1", all[0].url)
        assertEquals("Make one", all[1].name)
        assertEquals("{\"name\": \"a\"}", all[1].body)
        assertEquals(2, all[1].headers.size)
        assertEquals(file.indexOf("### Make"), all[1].lensOffset)
        assertEquals(file.indexOf("GET "), all[0].lensOffset)
        assertEquals(all[1], HttpFileParser.at(all, file.indexOf("Bearer")))
    }

    @Test
    fun windowsLineEndingsReadTheSame() {
        val all = HttpFileParser.parse(file.replace("\n", "\r\n"))
        assertEquals("{\"name\": \"a\"}", all[1].body)
        assertEquals(3, all.size)
    }

    @Test
    fun whatCannotBeSentSaysWhy() {
        assertNotNull(HttpFileParser.parse("TRACE https://a.b").single().problem)
        assertNotNull(HttpFileParser.parse("GET https://a.b\n\nbody").single().problem)
        assertNull(HttpFileParser.parse("DELETE https://a.b").single().problem)
        assertEquals(0, HttpFileParser.parse("###\n# nothing\n").size)
    }

    @Test
    fun variablesComeFromBothFiles() {
        val env = HttpFileParser.dotEnv("# x\nexport host=\"a.example\"\nbad line\n")
        assertEquals(mapOf("host" to "a.example"), env)
        val json = HttpFileParser.environments("""{"${'$'}shared":{"v":2},"dev":{"token":"t"},"prod":{"token":"p"}}""")
        assertEquals(listOf("dev", "prod"), json.keys.toList())
        assertEquals("2", json.getValue("dev").getValue("v"))
        val filled = HttpFileParser.fill(HttpFileParser.parse(file)[1], env + json.getValue("dev"))
        assertEquals(emptyList<String>(), filled.missing)
        assertEquals("https://a.example/items", filled.request.url)
        assertEquals("Bearer t", filled.request.headers[1].second)
        assertEquals(listOf("host"), HttpFileParser.fill(HttpFileParser.parse(file)[0], emptyMap()).missing)
    }
}
