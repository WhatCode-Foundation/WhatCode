package com.whatcode.api

import com.whatcode.lsp.Json
import com.whatcode.settings.ValueStore

/**
 * Saved collections, the history and the environments of the API tester, kept on this phone and left out of settings
 * backups, because requests can carry keys. No Android here (unit tested).
 */
class ApiStore(private val store: ValueStore) {

    private fun read(key: String): Any? = (store.get(key) as? String)?.let { runCatching { Json.parse(it) }.getOrNull() }

    private fun requests(value: Any?): List<ApiRequest> =
        (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { ApiRequest.fromMap(it) }

    fun collections(): Map<String, List<ApiRequest>> =
        (read(COLLECTIONS) as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to requests(it.value) }

    private fun writeCollections(all: Map<String, List<ApiRequest>>) =
        store.put(COLLECTIONS, Json.write(all.mapValues { e -> e.value.map { it.toMap() } }))

    /** Adds [request] to a collection, in place of one of the same name. */
    fun save(collection: String, request: ApiRequest) {
        val all = LinkedHashMap(collections())
        all[collection] = all[collection].orEmpty().filter { it.name != request.name } + request
        writeCollections(all)
    }

    /** Adds a whole imported collection, under a name that is not taken. Returns that name. */
    fun add(name: String, requests: List<ApiRequest>): String {
        val all = LinkedHashMap(collections())
        var free = name
        var n = 2
        while (free in all) free = "$name ${n++}"
        all[free] = requests
        writeCollections(all)
        return free
    }

    fun delete(collection: String, request: ApiRequest? = null) {
        val all = LinkedHashMap(collections())
        val left = if (request == null) emptyList() else all[collection].orEmpty().filter { it != request }
        if (left.isEmpty()) all.remove(collection) else all[collection] = left
        writeCollections(all)
    }

    /** What was sent, newest first, with its variables not filled in. */
    fun history(): List<ApiRequest> = requests(read(HISTORY))

    fun remember(request: ApiRequest) {
        val all = (listOf(request) + history().filter { it != request }).take(MOST_HISTORY)
        store.put(HISTORY, Json.write(all.map { it.toMap() }))
    }

    fun clearHistory() = store.put(HISTORY, null)

    /** Each environment's name and its `NAME=value` lines. */
    fun environments(): Map<String, String> =
        (read(ENVIRONMENTS) as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value.toString() }

    fun setEnvironment(name: String, lines: String?) {
        val all = LinkedHashMap(environments())
        if (lines == null) all.remove(name) else all[name] = lines
        store.put(ENVIRONMENTS, Json.write(all))
        if (lines == null && environment() == name) select(null)
    }

    fun environment(): String? = (store.get(SELECTED) as? String)?.takeIf { it in environments() }

    fun select(name: String?) = store.put(SELECTED, name)

    companion object {
        const val FILE = "api_tester"
        private const val COLLECTIONS = "collections"
        private const val HISTORY = "history"
        private const val ENVIRONMENTS = "environments"
        private const val SELECTED = "environment"
        private const val MOST_HISTORY = 50
    }
}
