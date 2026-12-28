package com.whatcode.assistant

import com.whatcode.remote.SecretLock
import com.whatcode.settings.ValueStore

/**
 * The address of a service, as the assistant needs it: a host and an optional path such as `/v1`. It is https, except
 * for a server on this phone ([local]), which may be plain http and takes no key.
 */
class Endpoint(val text: String, val host: String, val local: Boolean = false) {

    /** Where a chat request is sent. */
    val chatUrl: String get() = "$text/chat/completions"

    companion object {
        private val AUTHORITY = Regex("""[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?(:[0-9]{1,5})?""")
        private const val MAX_PATH = 200

        private val LOOPBACK = setOf("127.0.0.1", "localhost")

        /**
         * The address [raw] stands for, or null when it is not an https address of a server, or a plain http address of
         * 127.0.0.1 or localhost (no user name, query or odd path).
         */
        fun parse(raw: String): Endpoint? {
            val all = raw.trim().trimEnd('/')
            val plain = all.startsWith("http://")
            val scheme = if (plain) "http://" else "https://"
            if (!all.startsWith(scheme)) return null
            val rest = all.removePrefix(scheme)
            val authority = rest.substringBefore('/')
            val path = rest.substring(authority.length)
            if (!AUTHORITY.matches(authority)) return null
            if (path.length > MAX_PATH || path.any { it.isWhitespace() || it == '?' || it == '#' || it == '\\' || it == '%' }) return null
            if (path.split('/').any { it == ".." || it == "." }) return null
            val host = authority.lowercase()
            if (plain) {
                if (host.substringBefore(':') !in LOOPBACK) return null
                if (':' in host && host.substringAfter(':').toInt() !in 1..65535) return null
            }
            return Endpoint("$scheme$host$path", host, plain)
        }
    }
}

/**
 * The choices for the assistant. [values] may be part of a settings backup; [secrets] never is. The key is locked
 * together with the host it was typed for and is only given back for that host, so changing the address (by hand or by
 * importing settings) never sends it somewhere else. A server on this phone takes no key, so which one the person chose
 * is kept in [secrets] too: an imported address of one is not used until it is chosen here. The assistant is off until
 * the person turns it on. No Android here (unit tested).
 */
class AssistantSettings(private val values: ValueStore, private val secrets: ValueStore, private val lock: SecretLock) {

    var enabled: Boolean
        get() = values.get(ENABLED) as? Boolean ?: false
        set(v) = values.put(ENABLED, v)

    /** Whether the circle may also be used over other apps (Beta). The system's accessibility switch is needed too. */
    var phone: Boolean
        get() = values.get(PHONE) as? Boolean ?: false
        set(v) = values.put(PHONE, v)

    /** "Always allow" outside the app: steps that are not risky run without asking. */
    var phoneAuto: Boolean
        get() = values.get(PHONE_AUTO) as? Boolean ?: false
        set(v) = values.put(PHONE_AUTO, v)

    /** How long Snooze on a reminder waits. */
    var snoozeMinutes: Int
        get() = values.get(SNOOZE) as? Int ?: 10
        set(v) = values.put(SNOOZE, v)

    /** The look of the bubble's panels, in WhatCode and outside: a bottom sheet, or a floating card. */
    var bubbleSheet: Boolean
        get() = values.get(BUBBLE_SHEET) as? Boolean ?: false
        set(v) = values.put(BUBBLE_SHEET, v)

    /** True after the person dragged the floating circle away; a running task or a question still shows it. */
    var orbHidden: Boolean
        get() = values.get(ORB_HIDDEN) as? Boolean ?: false
        set(v) = values.put(ORB_HIDDEN, v)

    /** The saved address, or an empty text when none is saved or the saved one is no good. */
    var address: String
        get() = (values.get(ENDPOINT) as? String)?.let { Endpoint.parse(it)?.text } ?: ""
        set(v) {
            val parsed = Endpoint.parse(v)
            values.put(ENDPOINT, parsed?.text)
            // Typed or picked on this phone, which is what allows a server without a key.
            secrets.put(LOCAL, parsed?.takeIf { it.local }?.host)
        }

    var model: String
        get() = (values.get(MODEL) as? String)?.takeIf(::isModel) ?: ""
        set(v) = values.put(MODEL, v.trim().takeIf(::isModel))

    /** The most characters of text that are sent in one request. */
    var maxChars: Int
        get() = (values.get(MAX_CHARS) as? Int)?.takeIf { it in CHARS_RANGE } ?: DEFAULT_CHARS
        set(v) = values.put(MAX_CHARS, v.coerceIn(CHARS_RANGE))

    /** How many helpers of the agent may work at the same time. */
    var maxHelpers: Int
        get() = (values.get(MAX_HELPERS) as? Int)?.takeIf { it in HELPERS_RANGE } ?: DEFAULT_HELPERS
        set(v) = values.put(MAX_HELPERS, v.coerceIn(HELPERS_RANGE))

    /** Whether web testing sub-agents attach screenshot images for vision-capable models. */
    var vision: Boolean
        get() = values.get(VISION) as? Boolean ?: false
        set(v) = values.put(VISION, v)

    val endpoint: Endpoint? get() = Endpoint.parse(address)

    /** A lighter model for quick jobs; empty means the main [model] does them too. */
    var smallModel: String
        get() = (values.get(SMALL_MODEL) as? String)?.takeIf(::isModel) ?: ""
        set(v) = values.put(SMALL_MODEL, v.trim().takeIf(::isModel))

    /**
     * A server on this phone for the small model, or empty for the same service as the main one. No other address is
     * taken, so there is only ever one key, sent to one host.
     */
    var smallAddress: String
        get() = (values.get(SMALL_ENDPOINT) as? String)?.let { Endpoint.parse(it) }?.takeIf { it.local }?.text ?: ""
        set(v) {
            val parsed = Endpoint.parse(v)?.takeIf { it.local }
            values.put(SMALL_ENDPOINT, parsed?.text)
            secrets.put(SMALL_LOCAL, parsed?.host)
        }

    /** Where quick jobs go. A server of this phone counts only once it was chosen here, not merely imported. */
    val smallEndpoint: Endpoint?
        get() = Endpoint.parse(smallAddress)?.takeIf { secrets.get(SMALL_LOCAL) == it.host } ?: endpoint

    /** Suggest code while typing. It sends without asking each time, so it is kept where no import can switch it on. */
    var inline: Boolean
        get() = secrets.get(INLINE) == "on"
        set(v) = secrets.put(INLINE, if (v) "on" else null)

    /** Uses the server on this phone at [server] with [name], and lowers the text limit to what a small model can take. */
    fun useLocal(server: String, name: String) {
        if (Endpoint.parse(server)?.local != true) return
        address = server
        model = name
        maxChars = minOf(maxChars, LocalServers.LOCAL_CHARS)
    }

    /** Locks [key] for the present address and saves it; null (or empty) removes it. False when there is no address to lock it to. */
    fun setKey(key: String?): Boolean {
        val clean = key?.trim().orEmpty()
        if (clean.isEmpty()) {
            secrets.put(KEY, null)
            return true
        }
        val host = endpoint?.takeIf { !it.local }?.host ?: return false
        secrets.put(KEY, lock.lock("$host\n$clean".toByteArray(Charsets.UTF_8)))
        return true
    }

    /** The key for the present address, or null. Always null for a server on this phone. */
    fun key(): String? {
        val host = endpoint?.takeIf { !it.local }?.host ?: return null
        val locked = secrets.get(KEY) as? String ?: return null
        val plain = lock.open(locked)?.toString(Charsets.UTF_8) ?: return null
        return if (plain.substringBefore('\n') == host) plain.substringAfter('\n').takeIf { it.isNotEmpty() } else null
    }

    /** What is still to be set before a request can be sent, in words for the person; null when nothing is. */
    fun missing(): String? = when {
        !enabled -> "The assistant is off. Turn it on in Settings > Tools > Assistant."
        endpoint == null -> "Type the address of the service in Settings > Tools > Assistant."
        model.isEmpty() -> "Type the name of the model in Settings > Tools > Assistant."
        endpoint?.local == true && secrets.get(LOCAL) != endpoint?.host ->
            "Choose the server on this phone again in Settings > Tools > Assistant."
        endpoint?.local != true && key() == null -> "Add your key in Settings > Tools > Assistant."
        else -> null
    }

    /** Turns the assistant off and forgets the address, the model and the limit. The key stays, tied to its address. */
    fun reset() {
        for (name in listOf(ENABLED, ORB_HIDDEN, PHONE, PHONE_AUTO, BUBBLE_SHEET, SNOOZE, ENDPOINT, MODEL, MAX_CHARS, MAX_HELPERS, VISION, SMALL_MODEL, SMALL_ENDPOINT)) values.put(name, null)
        for (name in listOf(LOCAL, SMALL_LOCAL, INLINE)) secrets.put(name, null)
    }

    companion object {
        const val FILE = "assistant"
        const val ENABLED = "enabled"
        const val ORB_HIDDEN = "orb_hidden"
        const val PHONE = "phone"
        const val PHONE_AUTO = "phone_auto"
        const val BUBBLE_SHEET = "bubble_sheet"
        const val SNOOZE = "snooze_minutes"
        const val ENDPOINT = "endpoint"
        const val MODEL = "model"
        const val MAX_CHARS = "max_chars"
        const val VISION = "vision"
        const val MAX_HELPERS = "max_helpers"
        const val DEFAULT_HELPERS = 5
        val HELPERS_RANGE = 1..20
        val HELPERS_PRESETS = listOf(2, 3, 5, 8)
        const val SMALL_MODEL = "small_model"
        const val SMALL_ENDPOINT = "small_endpoint"
        const val SMALL_LOCAL = "assistant.small_local"
        const val INLINE = "assistant.inline"
        const val KEY = "assistant.key"
        const val LOCAL = "assistant.local"

        const val MAX_MODEL = 100
        const val DEFAULT_CHARS = 20_000

        /** A name of a model that can be saved: not empty, no spaces or control characters, at most [MAX_MODEL] long. */
        fun isModel(text: String) = text.isNotEmpty() && text.length <= MAX_MODEL && text.none { it < ' ' || it.isWhitespace() }
        val CHARS_RANGE = 1_000..200_000
        val CHARS_PRESETS = listOf(5_000, 20_000, 60_000)
    }
}
