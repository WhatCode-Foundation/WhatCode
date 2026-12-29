package com.whatcode.actions

import com.whatcode.R

/** The triggers and phone steps the block editor offers, each with its fields. */
object ActionCatalog {

    val TRIGGERS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "phrase" to listOf("say" to R.string.action_say_hint),
        "button" to emptyList(),
        "time" to listOf("at" to R.string.action_at_hint, "days" to R.string.action_days_hint),
        "battery" to listOf("below" to R.string.action_below_hint, "above" to R.string.action_above_hint),
        "charging" to listOf("state" to R.string.action_on_off_hint),
        "wifi" to listOf("state" to R.string.action_connected_hint),
        "bluetooth" to listOf("state" to R.string.action_connected_hint, "name" to R.string.action_device_hint),
        "notification" to listOf("app" to R.string.action_app_hint, "contains" to R.string.action_contains_hint),
        "app" to listOf("name" to R.string.action_app_hint),
    )

    val TOOLS: List<Pair<String, List<Pair<String, Int>>>> = listOf(
        "open_app" to listOf("name" to R.string.action_app_hint),
        "open_url" to listOf("url" to R.string.action_url_hint),
        "notify" to listOf("text" to R.string.action_text_hint),
        "speak" to listOf("text" to R.string.action_text_hint),
        "copy" to listOf("text" to R.string.action_text_hint),
        "tap" to listOf("text" to R.string.action_tap_hint),
        "type" to listOf("text" to R.string.action_text_hint),
        "press" to listOf("button" to R.string.action_button_hint),
        "web" to listOf("url" to R.string.action_url_hint),
        "termux" to listOf("command" to R.string.action_command_hint),
        "ai" to listOf("prompt" to R.string.action_prompt_hint),
    )

    private val LABELS = mapOf(
        "ask" to R.string.action_step_ask,
        "phrase" to R.string.action_on_phrase,
        "button" to R.string.action_on_button,
        "time" to R.string.action_on_time,
        "battery" to R.string.action_on_battery,
        "charging" to R.string.action_on_charging,
        "wifi" to R.string.action_on_wifi,
        "bluetooth" to R.string.action_on_bluetooth,
        "notification" to R.string.action_on_notification,
        "app" to R.string.action_on_app,
        "open_app" to R.string.action_do_open_app,
        "open_url" to R.string.action_do_open_url,
        "notify" to R.string.action_do_notify,
        "speak" to R.string.action_do_speak,
        "copy" to R.string.action_do_copy,
        "tap" to R.string.action_do_tap,
        "type" to R.string.action_do_type,
        "press" to R.string.action_do_press,
        "web" to R.string.action_do_web,
        "termux" to R.string.action_do_termux,
        "ai" to R.string.action_do_prompt,
    )

    fun label(key: String): Int = LABELS.getValue(key)
}
