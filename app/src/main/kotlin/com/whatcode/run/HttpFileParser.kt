package com.whatcode.run

import com.whatcode.lsp.Json

/** One request of a `.http` or `.rest` file, as written: the `{{variables}}` are filled in just before it is sent. */
data class HttpRequest(
    val name: String,
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: String,
    /** Where in the text the request begins: its `###` line when it has one, else its request line. */
    val start: Int,
    /** The first character after the request. */
    val end: Int,
    /** The start of the line its Run words are drawn on. */
    val lensOffset: Int,
    /** Why it cannot be sent, or null. */
    val problem: String? = null,
)

/** Reads `.http` and `.rest` files and the variables beside them. No Android here (unit tested). */
object HttpFileParser {
    private val METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
    private val VARIABLE = Regex("\\{\\{\\s*([A-Za-z0-9_.\\-$]+)\\s*\\}\\}")
    private const val SHARED = "\$shared"

    fun isHttpFile(name: String?): Boolean =
        name != null && (name.endsWith(".http", ignoreCase = true) || name.endsWith(".rest", ignoreCase = true))

    private class Line(val start: Int, val text: String)

    private fun lines(text: String): List<Line> {
        val out = ArrayList<Line>()
        var at = 0
        while (at < text.length) {
            var end = at
            while (end < text.length && text[end] != '\n' && text[end] != '\r') end++
            out.add(Line(at, text.substring(at, end)))
            at = if (end + 1 < text.length && text[end] == '\r' && text[end + 1] == '\n') end + 2 else end + 1
        }
        return out
    }

    private fun isComment(line: String) = line.startsWith("#") || line.startsWith("//")

    fun parse(text: String): List<HttpRequest> {
        val all = lines(text)
        val out = ArrayList<HttpRequest>()
        var from = 0
        while (from < all.size) {
            var to = from + 1
            while (to < all.size && !all[to].text.startsWith("###")) to++
            val end = if (to < all.size) all[to].start else text.length
            read(all.subList(from, to), end)?.let { out.add(it) }
            from = to
        }
        return out
    }

    private fun read(block: List<Line>, end: Int): HttpRequest? {
        val separator = block.first().text.startsWith("###")
        var name = if (separator) block.first().text.trimStart('#').trim() else ""
        var i = if (separator) 1 else 0
        while (i < block.size) {
            val line = block[i].text.trim()
            if (line.isNotEmpty() && !isComment(line)) break
            val named = line.trimStart('#', '/').trim()
            if (named.startsWith("@name ")) name = named.removePrefix("@name ").trim()
            i++
        }
        if (i >= block.size) return null
        val requestLine = block[i]
        val words = requestLine.text.trim().split(Regex("\\s+")).toMutableList()
        if (words.size > 1 && words.last().startsWith("HTTP/")) words.removeAt(words.lastIndex)
        // A line that begins with a word in capitals names the method; otherwise it is the address of a GET.
        val named = words.size > 1 && words[0].all { it in 'A'..'Z' }
        val method = if (named) words.removeAt(0) else "GET"
        var url = words.joinToString(" ")
        i++
        while (i < block.size && block[i].text.startsWith(" ") && block[i].text.trim().let { it.startsWith("?") || it.startsWith("&") }) {
            url += block[i++].text.trim()
        }
        var problem = if (method in METHODS) null else "$method requests are not supported"
        val headers = ArrayList<Pair<String, String>>()
        while (i < block.size && block[i].text.isNotBlank()) {
            val line = block[i++].text.trim()
            if (isComment(line)) continue
            val colon = line.indexOf(':')
            if (colon <= 0) {
                problem = problem ?: "This is not a header: $line"
            } else {
                headers.add(line.substring(0, colon).trim() to line.substring(colon + 1).trim())
            }
        }
        val body = block.subList(minOf(i + 1, block.size), block.size).map { it.text }.dropLastWhile { it.isBlank() }
        if (method == "GET" && body.isNotEmpty()) problem = problem ?: "A GET request cannot have a body"
        val start = block.first().start
        return HttpRequest(
            name, method, url, headers, body.joinToString("\n"), start, end,
            if (separator) start else requestLine.start, problem,
        )
    }

    /** The request the cursor at [offset] is in, or null when there is none there. */
    fun at(requests: List<HttpRequest>, offset: Int): HttpRequest? =
        requests.lastOrNull { offset >= it.start }?.takeIf { offset <= it.end }

    /** The variables of a `.env` file: `NAME=value` lines, with `export` and quotes allowed. */
    fun dotEnv(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim().removePrefix("export ")
            val eq = line.indexOf('=')
            if (line.startsWith("#") || eq <= 0) continue
            var value = line.substring(eq + 1).trim()
            if (value.length >= 2 && (value.first() == '"' || value.first() == '\'') && value.last() == value.first()) {
                value = value.substring(1, value.length - 1)
            }
            out[line.substring(0, eq).trim()] = value
        }
        return out
    }

    /**
     * The environments of `http-client.env.json`, each with what `$shared` gives all of them. Empty for a file that
     * is not such JSON.
     */
    fun environments(json: String): Map<String, Map<String, String>> {
        val root = runCatching { Json.parse(json.removePrefix("\uFEFF")) }.getOrNull() as? Map<*, *> ?: return emptyMap()
        fun values(v: Any?): Map<String, String> = (v as? Map<*, *>).orEmpty().entries
            .filter { it.value != null && it.value !is Map<*, *> && it.value !is List<*> }
            .associate { it.key.toString() to plain(it.value!!) }
        val shared = values(root[SHARED])
        val out = LinkedHashMap<String, Map<String, String>>()
        for ((k, v) in root) if (k != SHARED && v is Map<*, *>) out[k.toString()] = shared + values(v)
        if (out.isEmpty() && shared.isNotEmpty()) out[SHARED] = shared
        return out
    }

    private fun plain(v: Any): String =
        if (v is Double && v % 1.0 == 0.0 && v in -1e15..1e15) v.toLong().toString() else v.toString()

    class Filled(val request: HttpRequest, val missing: List<String>)

    /** [request] with [variables] put in; [Filled.missing] names those that have no value. */
    fun fill(request: HttpRequest, variables: Map<String, String>): Filled {
        val missing = LinkedHashSet<String>()
        fun put(s: String) = VARIABLE.replace(s) { m ->
            variables[m.groupValues[1]] ?: m.value.also { missing.add(m.groupValues[1]) }
        }
        val filled = request.copy(
            url = put(request.url),
            headers = request.headers.map { put(it.first) to put(it.second) },
            body = put(request.body),
        )
        return Filled(filled, missing.toList())
    }
}
