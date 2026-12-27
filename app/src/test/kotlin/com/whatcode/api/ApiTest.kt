package com.whatcode.api

import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTest {

    @Test
    fun aCurlCommandIsRead() {
        val r = ApiImport.curl("curl 'https://a.test/x' \\\n -H 'Accept: application/json' -u me:pw --data-raw '{\"a\": \"b c\"}'")
        assertEquals("POST", r.method)
        assertEquals("https://a.test/x", r.url)
        assertEquals("{\"a\": \"b c\"}", r.body)
        assertTrue("Authorization: Basic bWU6cHc=" in r.headers)
        assertEquals("https://a.test/?q=a+b", ApiImport.curl("curl -G https://a.test/ --data-urlencode \"q=a b\"").url)
    }

    @Test(expected = IllegalArgumentException::class)
    fun anOpenQuoteIsRefused() {
        ApiImport.curl("curl 'https://a.test")
    }

    @Test
    fun aPostmanCollectionIsReadWithFoldersAndAuth() {
        val (name, list) = ApiImport.postman(
            """{"info":{"name":"Shop"},"auth":{"type":"bearer","bearer":[{"key":"token","value":"{{t}}"}]},
            "item":[{"name":"Users","item":[{"name":"One","request":{"method":"GET","url":{"raw":"https://a.test/u"}}}]},
            {"name":"Gql","request":{"method":"POST","url":"https://a.test/g","body":{"mode":"graphql","graphql":{"query":"{ a }"}}}}]}""",
        )
        assertEquals("Shop", name)
        assertEquals("Users / One", list[0].name)
        assertEquals("Authorization: Bearer {{t}}", list[0].headers)
        assertTrue(list[1].graphql)
    }

    @Test
    fun graphqlIsSentAsJson() {
        val sent = ApiRequest(url = "https://a.test", body = "{ a }", graphql = true, variables = "{\"n\": 1}").toHttp()
        assertEquals("POST", sent.method)
        assertEquals("{\"query\":\"{ a }\",\"variables\":{\"n\":1}}", sent.body)
    }

    @Test
    fun aRequestSurvivesAnHttpFile() {
        val rest = ApiRequest("Make", "POST", "{{base}}/x", "Accept: */*", "{\"a\":1}")
        val gql = ApiRequest("Ask", "POST", "https://a.test/g", "", "query {\n  a\n\n  b\n}", true, "{\"n\":1}")
        assertEquals(listOf(rest, gql), ApiRequest.fromHttpFile(rest.toHttpFile() + "\n" + gql.toHttpFile()))
    }

    @Test
    fun aQueryIsBuiltFromTheSchema() {
        val schema = GraphqlSchema.parse(
            """{"data":{"__schema":{"queryType":{"name":"Query"},"types":[
            {"kind":"OBJECT","name":"Query","fields":[{"name":"user","args":[{"name":"id","type":{"kind":"NON_NULL","ofType":{"kind":"SCALAR","name":"ID"}}}],"type":{"kind":"OBJECT","name":"User"}}]},
            {"kind":"OBJECT","name":"User","fields":[{"name":"name","args":[],"type":{"kind":"SCALAR","name":"String"}},{"name":"friend","args":[],"type":{"kind":"OBJECT","name":"User"}}]},
            {"kind":"SCALAR","name":"ID"},{"kind":"SCALAR","name":"String"}]}}}""",
        )!!
        val (query, variables) = schema.operation("query", schema.types.getValue("Query").fields[0])
        assertEquals("query User(\$id: ID!) {\n  user(id: \$id) {\n    name\n  }\n}", query)
        assertEquals("{\"id\":null}", variables)
    }

    @Test
    fun theStoreKeepsCollectionsAndHistory() {
        val map = HashMap<String, Any>()
        val store = ApiStore(object : ValueStore {
            override fun get(key: String): Any? = map[key]
            override fun put(key: String, value: Any?) {
                if (value == null) map.remove(key) else map[key] = value
            }
        })
        val r = ApiRequest("a", url = "https://a.test")
        store.save("c", r)
        store.save("c", r.copy(method = "DELETE"))
        assertEquals(1, store.collections().getValue("c").size)
        assertEquals("c 2", store.add("c", listOf(r)))
        store.remember(r)
        store.remember(r)
        assertEquals(listOf(r), store.history())
    }
}
