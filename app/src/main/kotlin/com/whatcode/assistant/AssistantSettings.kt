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
 *
 * The Agent ([agent]) and the Assistant each have their own switch, address, model, key and text limit. The Agent keeps
 * the names used before the two were split.
 */
class AssistantSettings(
    private val values: ValueStore,
    private val secrets: ValueStore,
    private val lock: SecretLock,
    val agent: Boolean = true,
) {
    private val enabledName = if (agent) ENABLED else BUBBLE_ENABLED
    private val endpointName = if (agent) ENDPOINT else BUBBLE_ENDPOINT
    private val modelName = if (agent) MODEL else BUBBLE_MODEL
    private val maxName = if (agent) MAX_CHARS else BUBBLE_MAX_CHARS
    private val keyName = if (agent) KEY else BUBBLE_KEY
    private val localName = if (agent) LOCAL else BUBBLE_LOCAL
    private val title = if (agent) "Agent" else "Assistant"

    var enabled: Boolean
        get() = values.get(enabledName) as? Boolean ?: false
        set(v) = values.put(enabledName, v)

    /** Whether the circle may also be used over other apps (Beta). The system's accessibility switch is needed too. */
    var phone: Boolean
        get() = values.get(PHONE) as? Boolean ?: false
        set(v) = values.put(PHONE, v)

    /** "Always allow" outside the app: steps that are not risky run without asking. */
    var phoneAuto: Boolean
        get() = values.get(PHONE_AUTO) as? Boolean ?: false
        set(v) = values.put(PHONE_AUTO, v)

    /** Whether the microphone waits for a wake phrase. Kept where no import can switch it on. */
    var wake: Boolean
        get() = secrets.get(WAKE) == "on"
        set(v) = secrets.put(WAKE, if (v) "on" else null)

    /** Whether listening is kept alive by a permanent notification even when WhatCode is the phone's assistant. */
    var wakeNotification: Boolean
        get() = secrets.get(WAKE_NOTIFICATION) == "on"
        set(v) = secrets.put(WAKE_NOTIFICATION, if (v) "on" else null)

    /** The person's own wake phrases, as typed. */
    var wakePhrases: String
        get() = values.get(WAKE_PHRASES) as? String ?: ""
        set(v) = values.put(WAKE_PHRASES, v.trim().take(MAX_PHRASES).takeIf { it.isNotEmpty() })

    /** How long an app asked for on the lock screen waits for the unlock. */
    var lockWaitMinutes: Int
        get() = (values.get(LOCK_WAIT) as? Int)?.takeIf { it in LOCK_WAIT_RANGE } ?: DEFAULT_LOCK_WAIT
        set(v) = values.put(LOCK_WAIT, v.coerceIn(LOCK_WAIT_RANGE))

    /** Whether risky actions wait for the unlock. Kept where no import can switch it off. */
    var requireUnlock: Boolean
        get() = secrets.get(REQUIRE_UNLOCK) == "on"
        set(v) = secrets.put(REQUIRE_UNLOCK, if (v) "on" else null)

    /** Whether a picture of the screen is sent when an app shares no text. Kept out of backups: it is a consent. */
    var sendScreenshot: Boolean
        get() = secrets.get(SCREENSHOT) == "on"
        set(v) = secrets.put(SCREENSHOT, if (v) "on" else null)

    /** How long Snooze on a reminder waits. */
    var snoozeMinutes: Int
        get() = values.get(SNOOZE) as? Int ?: 10
        set(v) = values.put(SNOOZE, v)

    /** Whether the bubble keeps listening after a spoken answer. */
    var followUp: Boolean
        get() = values.get(FOLLOW_UP) as? Boolean ?: true
        set(v) = values.put(FOLLOW_UP, v)

    /** How long it waits for the next sentence. */
    var followSeconds: Int
        get() = (values.get(FOLLOW_SECONDS) as? Int)?.takeIf { it in FOLLOW_RANGE } ?: DEFAULT_FOLLOW
        set(v) = values.put(FOLLOW_SECONDS, v.coerceIn(FOLLOW_RANGE))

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
        get() = (values.get(endpointName) as? String)?.let { Endpoint.parse(it)?.text } ?: ""
        set(v) {
            val parsed = Endpoint.parse(v)
            values.put(endpointName, parsed?.text)
            // Typed or picked on this phone, which is what allows a server without a key.
            secrets.put(localName, parsed?.takeIf { it.local }?.host)
        }

    var model: String
        get() = (values.get(modelName) as? String)?.takeIf(::isModel) ?: ""
        set(v) = values.put(modelName, v.trim().takeIf(::isModel))

    /** The most characters of text that are sent in one request. */
    var maxChars: Int
        get() = (values.get(maxName) as? Int)?.takeIf { it in CHARS_RANGE } ?: DEFAULT_CHARS
        set(v) = values.put(maxName, v.coerceIn(CHARS_RANGE))

    /** How many helpers of the agent may work at the same time. */
    var maxHelpers: Int
        get() = (values.get(MAX_HELPERS) as? Int)?.takeIf { it in HELPERS_RANGE } ?: DEFAULT_HELPERS
        set(v) = values.put(MAX_HELPERS, v.coerceIn(HELPERS_RANGE))

    /** Whether web testing sub-agents attach screenshot images for vision-capable models. */
    var vision: Boolean
        get() = values.get(VISION) as? Boolean ?: false
        set(v) = values.put(VISION, v)

    val endpoint: Endpoint? get() = Endpoint.parse(address)

    /** How many days a chat is kept after it was last used. */
    var chatDays: Int
        get() = (values.get(CHAT_DAYS) as? Int)?.takeIf { it in CHAT_RANGE } ?: DEFAULT_CHAT_DAYS
        set(v) = values.put(CHAT_DAYS, v.coerceIn(CHAT_RANGE))

    /** Whether a lasting fact about the person is saved without asking first. */
    var saveFacts: Boolean
        get() = values.get(SAVE_FACTS) as? Boolean ?: true
        set(v) = values.put(SAVE_FACTS, v)

    /** Whether the card that shows after something is saved moves. */
    var cardAnimations: Boolean
        get() = values.get(CARD_ANIMATIONS) as? Boolean ?: true
        set(v) = values.put(CARD_ANIMATIONS, v)

    /** How long that card stays. */
    var cardSeconds: Int
        get() = (values.get(CARD_SECONDS) as? Int)?.takeIf { it in CARD_RANGE } ?: DEFAULT_CARD_SECONDS
        set(v) = values.put(CARD_SECONDS, v.coerceIn(CARD_RANGE))

    /** A lighter model for quick jobs; empty means the main [model] does them too. */
    var smallModel: String
        get() = if (!agent) "" else (values.get(SMALL_MODEL) as? String)?.takeIf(::isModel) ?: ""
        set(v) = values.put(SMALL_MODEL, v.trim().takeIf(::isModel))

    /**
     * A server on this phone for the small model, or empty for the same service as the main one. No other address is
     * taken, so there is only ever one key, sent to one host.
     */
    var smallAddress: String
        get() = if (!agent) "" else (values.get(SMALL_ENDPOINT) as? String)?.let { Endpoint.parse(it) }?.takeIf { it.local }?.text ?: ""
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

    /** The addresses of the services that have a saved key. One list, which the Agent and the Assistant both pick from. */
    val accounts: List<String>
        get() = (values.get(ACCOUNTS) as? String).orEmpty().split('\n').filter { Endpoint.parse(it) != null }

    private fun remember(saved: Boolean) {
        val host = endpoint?.host ?: return
        val others = accounts.filter { Endpoint.parse(it)?.host != host }
        values.put(ACCOUNTS, (if (saved) others + address else others).joinToString("\n").ifEmpty { null })
    }

    /** Locks [key] for the present address and saves it; null (or empty) removes it. False when there is no address to lock it to. */
    fun setKey(key: String?): Boolean {
        val clean = key?.trim().orEmpty()
        if (clean.isEmpty()) {
            secrets.put(keyName, null)
            endpoint?.host?.let { secrets.put(ACCOUNT + it, null) }
            remember(false)
            return true
        }
        val host = endpoint?.takeIf { !it.local }?.host ?: return false
        secrets.put(ACCOUNT + host, lock.lock("$host\n$clean".toByteArray(Charsets.UTF_8)))
        secrets.put(keyName, null)
        remember(true)
        return true
    }

    /** The key for the present address, or null. Always null for a server on this phone. */
    fun key(): String? {
        val host = endpoint?.takeIf { !it.local }?.host ?: return null
        // A key saved before there was one list is still found where it was.
        val locked = (secrets.get(ACCOUNT + host) ?: secrets.get(keyName)) as? String ?: return null
        val plain = lock.open(locked)?.toString(Charsets.UTF_8) ?: return null
        return if (plain.substringBefore('\n') == host) plain.substringAfter('\n').takeIf { it.isNotEmpty() } else null
    }

    /** What is still to be set before a request can be sent, in words for the person; null when nothing is. */
    fun missing(): String? = when {
        !enabled -> "The ${title.lowercase()} is off. Turn it on in Settings > Tools > $title."
        endpoint == null -> "Type the address of the service in Settings > Tools > $title."
        model.isEmpty() -> "Type the name of the model in Settings > Tools > $title."
        endpoint?.local == true && secrets.get(localName) != endpoint?.host ->
            "Choose the server on this phone again in Settings > Tools > $title."
        endpoint?.local != true && key() == null -> "Add your key in Settings > Tools > $title."
        else -> null
    }

    /**
     * Copies the address and the key of [other] into the places that are still empty here. Nothing that is already set is
     * replaced, and a key only goes with the host it was typed for.
     */
    fun fillFrom(other: AssistantSettings) {
        if (address.isEmpty() && other.address.isNotEmpty()) {
            values.put(endpointName, other.address)
            secrets.put(localName, other.secrets.get(other.localName))
        }
        val host = endpoint?.host ?: return
        if (secrets.get(keyName) == null && host == other.endpoint?.host && other.key() != null) {
            secrets.put(keyName, other.secrets.get(other.keyName))
        }
    }

    /** Once, when the two are first split: the Assistant starts with what was shared until then, without a model. */
    fun splitFrom(shared: AssistantSettings) {
        if (agent || secrets.get(SPLIT) != null) return
        if (values.get(enabledName) == null && shared.enabled) enabled = true
        if (values.get(maxName) == null) (values.get(shared.maxName) as? Int)?.let { maxChars = it }
        fillFrom(shared)
        secrets.put(SPLIT, "done")
    }

    /** Turns this one off and forgets its address, model and limit. The key stays, tied to its address. */
    fun reset() {
        val own = listOf(enabledName, endpointName, modelName, maxName)
        val other = if (agent) listOf(MAX_HELPERS, VISION, SMALL_MODEL, SMALL_ENDPOINT)
        else listOf(ORB_HIDDEN, PHONE, PHONE_AUTO, BUBBLE_SHEET, SNOOZE, FOLLOW_UP, FOLLOW_SECONDS, CHAT_DAYS, SAVE_FACTS, CARD_ANIMATIONS, CARD_SECONDS, LOCK_WAIT, WAKE_PHRASES)
        for (name in own + other) values.put(name, null)
        for (name in if (agent) listOf(localName, SMALL_LOCAL, INLINE) else listOf(localName, SCREENSHOT, REQUIRE_UNLOCK, WAKE, WAKE_NOTIFICATION)) secrets.put(name, null)
    }

    companion object {
        const val FILE = "assistant"
        const val ENABLED = "enabled"
        const val ORB_HIDDEN = "orb_hidden"
        const val PHONE = "phone"
        const val PHONE_AUTO = "phone_auto"
        const val BUBBLE_SHEET = "bubble_sheet"
        const val SNOOZE = "snooze_minutes"
        const val FOLLOW_UP = "follow_up"
        const val FOLLOW_SECONDS = "follow_seconds"
        const val DEFAULT_FOLLOW = 6
        val FOLLOW_RANGE = 3..60
        val FOLLOW_PRESETS = listOf(4, 6, 10, 15)
        const val CHAT_DAYS = "chat_days"
        const val SAVE_FACTS = "save_facts"
        const val DEFAULT_CHAT_DAYS = 30
        val CHAT_RANGE = 1..365
        val CHAT_PRESETS = listOf(7, 30, 90, 365)
        const val CARD_ANIMATIONS = "card_animations"
        const val WAKE = "assistant.wake"
        const val WAKE_NOTIFICATION = "assistant.wake_notification"
        const val WAKE_PHRASES = "wake_phrases"
        const val MAX_PHRASES = 300
        const val LOCK_WAIT = "lock_wait_minutes"
        const val DEFAULT_LOCK_WAIT = 3
        val LOCK_WAIT_RANGE = 1..60
        val LOCK_WAIT_PRESETS = listOf(1, 3, 5, 10)
        const val REQUIRE_UNLOCK = "assistant.require_unlock"
        const val SCREENSHOT = "assistant.screenshot"
        const val CARD_SECONDS = "card_seconds"
        const val DEFAULT_CARD_SECONDS = 4
        val CARD_RANGE = 2..30
        val CARD_PRESETS = listOf(2, 4, 8, 15)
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
        const val ACCOUNTS = "accounts"
        const val ACCOUNT = "assistant.account."
        const val LOCAL = "assistant.local"
        const val BUBBLE_ENABLED = "bubble_enabled"
        const val BUBBLE_ENDPOINT = "bubble_endpoint"
        const val BUBBLE_MODEL = "bubble_model"
        const val BUBBLE_MAX_CHARS = "bubble_max_chars"
        const val BUBBLE_KEY = "assistant.bubble_key"
        const val BUBBLE_LOCAL = "assistant.bubble_local"
        const val SPLIT = "assistant.split"

        const val MAX_MODEL = 100
        const val DEFAULT_CHARS = 20_000

        /** A name of a model that can be saved: not empty, no spaces or control characters, at most [MAX_MODEL] long. */
        fun isModel(text: String) = text.isNotEmpty() && text.length <= MAX_MODEL && text.none { it < ' ' || it.isWhitespace() }
        val CHARS_RANGE = 1_000..200_000
        val CHARS_PRESETS = listOf(5_000, 20_000, 60_000)
    }
}
