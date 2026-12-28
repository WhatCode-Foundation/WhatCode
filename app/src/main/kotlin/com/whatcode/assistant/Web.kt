package com.whatcode.assistant

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** Searches the web and reads pages of it for the agent. No Android here (unit tested). */
object Web {

    class Result(val title: String, val url: String, val snippet: String)

    private const val SEARCH = "https://html.duckduckgo.com/html/?q="
    private const val MOST_BYTES = 2_000_000
    private const val MOST_REDIRECTS = 5
    private const val MOST_RESULTS = 8
    private const val TIMEOUT_MS = 20_000

    fun search(query: String, stopped: () -> Boolean): String {
        if (query.isBlank()) throw ToolError("Give the words to search for.")
        val found = results(get(SEARCH + URLEncoder.encode(query.trim(), "UTF-8"), stopped).body)
        if (found.isEmpty()) return "No results. The search service may have refused the request; try web_fetch with an address you know."
        return found.joinToString("\n\n") { "${it.title}\n${it.url}\n${it.snippet}".trim() }
    }

    /** The results for [query] as they are. */
    fun lookUp(query: String, stopped: () -> Boolean): List<Result> =
        results(get(SEARCH + URLEncoder.encode(query.trim(), "UTF-8"), stopped).body)

    /** The page at [address] as the server sent it. */
    fun raw(address: String, stopped: () -> Boolean): String = get(address, stopped).body

    /** The page at [address] as text, with the address it ended up at. */
    fun fetch(address: String, stopped: () -> Boolean): String {
        val (type, body, last) = get(address, stopped)
        val words = if ("html" in type) text(body) else body
        return "$last\n\n${words.ifBlank { "(the page holds no text)" }}"
    }

    private data class Page(val type: String, val body: String, val url: String)

    private fun get(address: String, stopped: () -> Boolean): Page {
        var url = address(address)
        repeat(MOST_REDIRECTS + 1) {
            if (stopped()) throw ToolError("Stopped.")
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WhatCode")
                connection.setRequestProperty("Accept", "text/html, text/plain, application/json, */*;q=0.5")
                val status = connection.responseCode
                if (status in 300..399) {
                    val next = connection.getHeaderField("Location") ?: throw ToolError("The server redirected to nowhere.")
                    url = address(url.toURI().resolve(next).toString())
                    return@repeat
                }
                if (status >= 400) throw ToolError("The server answered $status.")
                val type = connection.contentType.orEmpty().lowercase()
                if (type.isNotEmpty() && listOf("text", "json", "xml", "javascript").none { it in type }) {
                    throw ToolError("That is not a page of text ($type).")
                }
                val out = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (out.size() < MOST_BYTES) {
                        if (stopped()) throw ToolError("Stopped.")
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
                val charset = Regex("charset=\"?([a-z0-9_-]+)").find(type)?.groupValues?.get(1)
                val body = runCatching { out.toString(charset ?: "UTF-8") }.getOrElse { out.toString("UTF-8") }
                return Page(type, body, url.toString())
            } catch (e: IOException) {
                throw ToolError("Could not read ${url.host}: ${e.message}")
            } finally {
                connection.disconnect()
            }
        }
        throw ToolError("Too many redirects.")
    }

    /** [raw] as a web address; only http and https are taken, and https is assumed. */
    fun address(raw: String): URL {
        val text = raw.trim()
        if (text.isEmpty()) throw ToolError("Give the address of the page.")
        val full = if ("://" in text) text else "https://$text"
        val url = runCatching { URI(full).toURL() }.getOrNull() ?: throw ToolError("That is not a web address.")
        if (url.protocol != "http" && url.protocol != "https") throw ToolError("Only http and https addresses are read.")
        if (url.userInfo != null) throw ToolError("An address with a user name in it is not opened.")
        return url
    }

    private val HIDDEN = Regex("(?is)<(script|style|svg|noscript|head)\\b.*?</\\1\\s*>|<!--.*?-->")
    private val LINK = Regex("(?is)<a\\b[^>]*?href\\s*=\\s*[\"'](https?://[^\"']+)[\"'][^>]*>(.*?)</a>")
    private val BREAK = Regex("(?i)</?(p|div|br|li|ul|ol|h[1-6]|tr|table|section|article|pre|header|footer|nav)\\b[^>]*>")
    private val TAG = Regex("(?s)<[^>]*>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

    /** The readable words of a page, with links kept as `words (address)`. */
    fun text(html: String): String {
        var out = HIDDEN.replace(html, " ")
        out = LINK.replace(out) { m ->
            val words = TAG.replace(m.groupValues[2], " ").trim()
            if (words.isEmpty()) " " else "$words (${m.groupValues[1]})"
        }
        out = BREAK.replace(out, "\n")
        out = entities(TAG.replace(out, " "))
        return out.lines().map { it.replace(Regex("[ \t\u00a0]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun entities(text: String): String = ENTITY.replace(text) { m ->
        val name = m.groupValues[1]
        val code = when {
            name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> null
        }
        when {
            code != null && Character.isValidCodePoint(code) -> String(Character.toChars(code))
            else -> NAMED[name] ?: m.value
        }
    }

    private val TITLE = Regex("(?is)<a\\b([^>]*\\bresult__a\\b[^>]*)>(.*?)</a>")
    private val SNIPPET = Regex("(?is)<(a|div|td)\\b[^>]*\\bresult__snippet\\b[^>]*>(.*?)</\\1>")
    private val HREF = Regex("href\\s*=\\s*\"([^\"]+)\"")

    /** The results on a page of the search service. */
    fun results(html: String): List<Result> {
        val titles = TITLE.findAll(html).toList()
        return titles.mapIndexedNotNull { i, m ->
            val href = HREF.find(m.groupValues[1])?.groupValues?.get(1)?.let { entities(it) } ?: return@mapIndexedNotNull null
            // The address is wrapped in one of the service's own.
            val wrapped = href.substringAfter("uddg=", "").substringBefore('&')
            val url = if (wrapped.isEmpty()) href else runCatching { URLDecoder.decode(wrapped, "UTF-8") }.getOrDefault(href)
            if (!url.startsWith("http") || "duckduckgo.com/y.js" in url) return@mapIndexedNotNull null
            val end = titles.getOrNull(i + 1)?.range?.first ?: html.length
            val snippet = SNIPPET.find(html.substring(m.range.last + 1, end))?.groupValues?.get(2).orEmpty()
            Result(words(m.groupValues[2]), url, words(snippet))
        }.take(MOST_RESULTS)
    }

    private fun words(html: String) = entities(TAG.replace(html, "")).replace(Regex("\\s+"), " ").trim()
}
