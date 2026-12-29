package com.whatcode.actions

import com.whatcode.R

/** The triggers and phone steps the block editor offers, each with its fields. */
object ActionCatalog {

    val TRIGGERS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "phrase" to listOf("say" to R.string.action_say_hint),
        "button" to emptyList(),
        "time" to listOf("at" to R.string.action_at_hint, "days" to R.string.action_days_hint),
    )

    val TOOLS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "open_app" to listOf("name" to R.string.action_app_hint),
        "open_url" to listOf("url" to R.string.action_url_hint),
        "notify" to listOf("text" to R.string.action_text_hint),
        "speak" to listOf("text" to R.string.action_text_hint),
        "copy" to listOf("text" to R.string.action_text_hint),
    )

    private val LABELS = mapOf(
        "ask" to R.string.action_step_ask,
        "phrase" to R.string.action_on_phrase,
        "button" to R.string.action_on_button,
        "time" to R.string.action_on_time,
        "open_app" to R.string.action_do_open_app,
        "open_url" to R.string.action_do_open_url,
        "notify" to R.string.action_do_notify,
        "speak" to R.string.action_do_speak,
        "copy" to R.string.action_do_copy,
    )

    fun label(key: String): Int = LABELS.getValue(key)
}
