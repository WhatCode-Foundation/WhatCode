package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import com.whatcode.lsp.Json
import java.io.IOException

/** The models a service offers, from its `/models` address. No Android here (unit tested). */
object ModelList {

    /** The names, sorted. Blocks, and throws [IOException] with words for the person. [key] is null for this phone. */
    fun fetch(http: HostHttp, endpoint: Endpoint, key: String?): List<String> {
        val headers = linkedMapOf("Accept" to "application/json", "User-Agent" to "WhatCode")
        if (!endpoint.local && key != null) headers["Authorization"] = "Bearer $key"
        val response = http.send(HostRequest("GET", endpoint.text + "/models", headers))
        if (response.status !in 200..299) throw IOException("The service answered with error ${response.status}.")
        return read(response.body)
    }

    fun read(body: String): List<String> {
        val root = try {
            Json.parse(body)
        } catch (_: Json.ParseException) {
            null
        }
        val data = root as? List<*> ?: (root as? Map<*, *>)?.let { it["data"] ?: it["models"] } as? List<*>
            ?: throw IOException("The service sent a list of models that could not be read.")
        return data.mapNotNull { entry -> (entry as? Map<*, *>)?.let { it["id"] ?: it["name"] } as? String ?: entry as? String }
            .filter(AssistantSettings::isModel).distinct().sorted()
    }
}
