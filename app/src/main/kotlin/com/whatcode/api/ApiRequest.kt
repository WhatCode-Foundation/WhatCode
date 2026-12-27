package com.whatcode.api

import com.whatcode.lsp.Json
import com.whatcode.run.HttpFileParser
import com.whatcode.run.HttpRequest

/** One request of the API tester, as typed: `{{variables}}` are filled in just before it is sent. No Android here. */
data class ApiRequest(
    val name: String = "",
    val method: String = "GET",
    val url: String = "",
    /** One `Name: value` per line. */
    val headers: String = "",
    /** The body of a REST request, or the query of a GraphQL one. */
    val body: String = "",
    val graphql: Boolean = false,
    /** The variables of a GraphQL query, as a JSON object; "" for none. */
    val variables: String = "",
) {

    /** What goes over the wire, before variables are filled in. Throws [IllegalArgumentException] with words. */
    fun toHttp(): HttpRequest {
        require(url.isNotBlank()) { "Type the address first" }
        val list = headers.lines().filter { it.isNotBlank() }.map { line ->
            val colon = line.indexOf(':')
            require(colon > 0) { "This is not a header: ${line.trim()}" }
            line.substring(0, colon).trim() to line.substring(colon + 1).trim()
        }
        val request = HttpRequest(name, method, url.trim(), list, body, 0, 0, 0)
        if (graphql) return graphqlHttp(request, body, variables)
        require(method != "GET" || body.isBlank()) { "A GET request cannot have a body" }
        return request
    }

    /** This request as one block of a `.http` file. */
    fun toHttpFile(): String = buildString {
        append("### ").append(name.replace('\n', ' ')).append('\n')
        append(if (graphql) "POST" else method).append(' ').append(url.trim()).append('\n')
        headers.lines().filter { it.isNotBlank() }.forEach { append(it.trim()).append('\n') }
        if (graphql) append(GRAPHQL_HEADER).append(": GraphQL\n")
        val text = if (graphql && variables.isNotBlank()) body.trimEnd() + "\n\n" + variables.trim() else body.trimEnd()
        if (text.isNotEmpty()) append('\n').append(text).append('\n')
    }

    fun toMap(): Map<String, Any> = mapOf(
        "name" to name, "method" to method, "url" to url, "headers" to headers,
        "body" to body, "graphql" to graphql, "variables" to variables,
    )

    companion object {
        val METHODS = listOf("GET", "POST", "PUT", "PATCH", "DELETE")
        private const val GRAPHQL_HEADER = "X-REQUEST-TYPE"

        fun fromMap(m: Map<*, *>): ApiRequest {
            fun text(key: String) = m[key] as? String ?: ""
            return ApiRequest(
                text("name"), text("method").takeIf { it in METHODS } ?: "GET", text("url"), text("headers"),
                text("body"), m["graphql"] == true, text("variables"),
            )
        }

        /** [request] sent as GraphQL: a POST of the query and its variables as JSON. */
        private fun graphqlHttp(request: HttpRequest, query: String, variables: String): HttpRequest {
            require(query.isNotBlank()) { "Write a query first" }
            val body = LinkedHashMap<String, Any?>()
            body["query"] = query
            if (variables.isNotBlank()) {
                body["variables"] = requireNotNull(jsonObject(variables)) { "The variables are not a JSON object" }
            }
            val headers = request.headers.filterNot { it.first.equals(GRAPHQL_HEADER, ignoreCase = true) }
            val typed = headers.any { it.first.equals("Content-Type", ignoreCase = true) }
            return request.copy(
                method = "POST",
                headers = if (typed) headers else headers + ("Content-Type" to "application/json"),
                body = Json.write(body),
            )
        }

        private fun jsonObject(text: String): Map<*, *>? = runCatching { Json.parse(text.trim()) }.getOrNull() as? Map<*, *>

        private fun isGraphql(request: HttpRequest) =
            request.headers.any { it.first.equals(GRAPHQL_HEADER, ignoreCase = true) && it.second.equals("GraphQL", ignoreCase = true) }

        /** The query and the variables of a GraphQL body: a JSON object after the last blank line is the variables. */
        private fun splitGraphql(body: String): Pair<String, String> {
            var at = body.lastIndexOf("\n\n")
            while (at >= 0) {
                val tail = body.substring(at).trim()
                if (tail.startsWith("{") && (jsonObject(tail) != null || "{{" in tail) && body.substring(0, at).isNotBlank()) {
                    return body.substring(0, at).trimEnd() to tail
                }
                at = body.lastIndexOf("\n\n", at - 1)
            }
            return body to ""
        }

        /** A request of a `.http` file that says it is GraphQL, made ready to send; any other one as it is. */
        fun prepared(request: HttpRequest): HttpRequest {
            if (!isGraphql(request)) return request
            val (query, variables) = splitGraphql(request.body)
            return graphqlHttp(request, query, variables)
        }

        /** The requests of a `.http` file, to open in the tester. */
        fun fromHttpFile(text: String): List<ApiRequest> = HttpFileParser.parse(text).filter { it.method in METHODS }.map {
            val graphql = isGraphql(it)
            val (body, variables) = if (graphql) splitGraphql(it.body) else it.body to ""
            val headers = it.headers.filterNot { h -> graphql && h.first.equals(GRAPHQL_HEADER, ignoreCase = true) }
            ApiRequest(it.name, it.method, it.url, headers.joinToString("\n") { h -> "${h.first}: ${h.second}" }, body, graphql, variables)
        }
    }
}
