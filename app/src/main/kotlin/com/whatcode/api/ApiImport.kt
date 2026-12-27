package com.whatcode.api

import com.whatcode.lsp.Json
import java.net.URLEncoder
import java.util.Base64

/** Reads a `curl` command and a Postman collection. No Android here (unit tested). */
object ApiImport {

    /** The words of a shell command: quotes, `$'…'` and a backslash at the end of a line are understood. */
    private fun words(command: String): List<String> {
        val out = ArrayList<String>()
        val word = StringBuilder()
        var started = false
        var quote = ' '
        var ansi = false
        var i = 0
        while (i < command.length) {
            val c = command[i]
            when {
                quote == '\'' && !ansi -> if (c == '\'') quote = ' ' else word.append(c)
                c == '\\' && i + 1 < command.length -> {
                    val next = command[++i]
                    when {
                        next == '\n' -> {}
                        next == '\r' -> if (command.getOrNull(i + 1) == '\n') i++
                        ansi -> word.append(if (next == 'n') '\n' else if (next == 't') '\t' else next)
                        // Inside double quotes a backslash only escapes these.
                        quote == '"' && next !in "\"\\$`" -> word.append('\\').append(next)
                        else -> word.append(next)
                    }
                    if (next != '\n' && next != '\r') started = true
                }
                quote != ' ' -> if (c == quote) {
                    quote = ' '
                    ansi = false
                } else word.append(c)
                c == '$' && command.getOrNull(i + 1) == '\'' -> {
                    quote = '\''
                    ansi = true
                    started = true
                    i++
                }
                c == '"' || c == '\'' -> {
                    quote = c
                    started = true
                }
                c.isWhitespace() -> {
                    if (started) out.add(word.toString())
                    word.setLength(0)
                    started = false
                }
                else -> {
                    word.append(c)
                    started = true
                }
            }
            i++
        }
        require(quote == ' ') { "A quote is not closed" }
        if (started) out.add(word.toString())
        return out
    }

    /** Options of curl that take a value the tester has no use for. */
    private val SKIPPED = setOf("-o", "--output", "-m", "--max-time", "--connect-timeout", "-w", "--write-out", "--retry", "-x", "--proxy")

    fun curl(command: String): ApiRequest {
        val all = words(command.trim().removePrefix("$ "))
        require(all.firstOrNull() == "curl") { "A cURL command begins with curl" }
        var method: String? = null
        var url = ""
        var get = false
        val headers = ArrayList<String>()
        val data = ArrayList<String>()
        var i = 1
        while (i < all.size) {
            var word = all[i++]
            var value: String? = null
            // `--name=value` and `-Xvalue` are one word.
            if (word.startsWith("--") && '=' in word) {
                value = word.substringAfter('=')
                word = word.substringBefore('=')
            } else if (word.length > 2 && word[0] == '-' && word[1] in "XHduAb") {
                value = word.substring(2)
                word = word.substring(0, 2)
            }
            fun next() = value ?: requireNotNull(all.getOrNull(i++)) { "$word needs a value" }
            when (word) {
                "-X", "--request" -> method = next().uppercase()
                "-H", "--header" -> headers.add(next())
                "-d", "--data", "--data-raw", "--data-binary", "--data-ascii", "--data-urlencode" -> {
                    val text = next()
                    require(word == "--data-raw" || !text.startsWith("@")) { "Data read from a file cannot be imported" }
                    data.add(if (word == "--data-urlencode") encodeField(text) else text)
                }
                "--json" -> {
                    data.add(next())
                    headers.add("Content-Type: application/json")
                    headers.add("Accept: application/json")
                }
                "-u", "--user" -> headers.add("Authorization: Basic " + Base64.getEncoder().encodeToString(next().toByteArray()))
                "-A", "--user-agent" -> headers.add("User-Agent: " + next())
                "-b", "--cookie" -> headers.add("Cookie: " + next())
                "--url" -> url = next()
                "-G", "--get" -> get = true
                "-I", "--head" -> throw IllegalArgumentException("HEAD requests are not supported")
                "-F", "--form" -> throw IllegalArgumentException("File forms are not supported")
                in SKIPPED -> next()
                else -> if (!word.startsWith("-")) url = word
            }
        }
        require(url.isNotEmpty()) { "The command has no address" }
        var body = data.joinToString("&")
        if (get && body.isNotEmpty()) {
            url += (if ('?' in url) "&" else "?") + body
            body = ""
        }
        val chosen = method ?: if (body.isEmpty()) "GET" else "POST"
        require(chosen in ApiRequest.METHODS) { "$chosen requests are not supported" }
        if (body.isNotEmpty() && headers.none { it.startsWith("Content-Type", ignoreCase = true) }) {
            headers.add("Content-Type: application/x-www-form-urlencoded")
        }
        return ApiRequest(method = chosen, url = url, headers = headers.joinToString("\n"), body = body)
    }

    private fun encodeField(text: String): String {
        val eq = text.indexOf('=')
        return if (eq < 0) URLEncoder.encode(text, "UTF-8")
        else (if (eq == 0) "" else text.substring(0, eq + 1)) + URLEncoder.encode(text.substring(eq + 1), "UTF-8")
    }

    /** A collection of Postman's format 2: its name, and its requests with the folder names in front. */
    fun postman(text: String): Pair<String, List<ApiRequest>> {
        val root = runCatching { Json.parse(text.removePrefix("\uFEFF")) }.getOrNull() as? Map<*, *>
        val items = root?.get("item") as? List<*>
        requireNotNull(items) { "This is not a Postman collection" }
        val out = ArrayList<ApiRequest>()
        fun walk(list: List<*>, folder: String, inherited: Map<*, *>?) {
            for (item in list.filterIsInstance<Map<*, *>>()) {
                val name = folder + (item["name"] as? String ?: "Request")
                val auth = item["auth"] as? Map<*, *> ?: inherited
                val children = item["item"] as? List<*>
                if (children != null) walk(children, "$name / ", auth)
                else (item["request"] as? Map<*, *>)?.let { r -> request(name, r, auth)?.let { out.add(it) } }
            }
        }
        walk(items, "", root["auth"] as? Map<*, *>)
        require(out.isNotEmpty()) { "The collection has no request that can be imported" }
        return ((root["info"] as? Map<*, *>)?.get("name") as? String ?: "Imported") to out
    }

    private fun pairs(value: Any?): List<Pair<String, String>> = (value as? List<*>).orEmpty()
        .filterIsInstance<Map<*, *>>()
        .filter { it["disabled"] != true }
        .mapNotNull { m -> (m["key"] as? String)?.let { it to (m["value"]?.toString() ?: "") } }

    private fun request(name: String, r: Map<*, *>, inherited: Map<*, *>?): ApiRequest? {
        val method = (r["method"] as? String ?: "GET").uppercase()
        if (method !in ApiRequest.METHODS) return null
        val url = r["url"] as? String ?: (r["url"] as? Map<*, *>)?.get("raw") as? String ?: return null
        val headers = ArrayList(pairs(r["header"]).map { "${it.first}: ${it.second}" })
        val auth = r["auth"] as? Map<*, *> ?: inherited
        fun authValue(kind: String, key: String) = pairs(auth?.get(kind)).firstOrNull { it.first == key }?.second.orEmpty()
        when (auth?.get("type")) {
            "bearer" -> headers.add("Authorization: Bearer " + authValue("bearer", "token"))
            "basic" -> headers.add(
                "Authorization: Basic " + Base64.getEncoder().encodeToString("${authValue("basic", "username")}:${authValue("basic", "password")}".toByteArray()),
            )
        }
        val body = r["body"] as? Map<*, *>
        val typed = headers.any { it.startsWith("Content-Type", ignoreCase = true) }
        return when (body?.get("mode")) {
            "graphql" -> {
                val g = body["graphql"] as? Map<*, *>
                ApiRequest(name, "POST", url, headers.joinToString("\n"), g?.get("query") as? String ?: "", true, g?.get("variables") as? String ?: "")
            }
            "urlencoded" -> {
                if (!typed) headers.add("Content-Type: application/x-www-form-urlencoded")
                // A {{variable}} must stay as written so that it can be filled in.
                fun encode(s: String) = if ("{{" in s) s else URLEncoder.encode(s, "UTF-8")
                ApiRequest(name, method, url, headers.joinToString("\n"), pairs(body["urlencoded"]).joinToString("&") { encode(it.first) + "=" + encode(it.second) })
            }
            else -> ApiRequest(name, method, url, headers.joinToString("\n"), body?.get("raw") as? String ?: "")
        }
    }
}
