package com.whatcode.plugins.api

import com.whatcode.plugins.ui.UiDocument
import com.whatcode.plugins.ui.UiParser

/** What a plugin can do to the screens of the app. Every answer comes through `done`, later. */
interface ScreenSurface {
    fun read(done: (ApiResult) -> Unit)
    fun press(number: Int, done: (ApiResult) -> Unit)
    fun type(number: Int, text: String, done: (ApiResult) -> Unit)
    fun draw(drawing: Drawing, done: (ApiResult) -> Unit)
    fun remove(plugin: String, id: String, done: (ApiResult) -> Unit)
    fun clear(plugin: String)
}

/** Something a plugin draws on the screen named [screen], or on every screen when it is "*". */
class Drawing(
    val plugin: String,
    val id: String,
    val screen: String,
    val place: String,
    val document: UiDocument,
    val onAction: (action: String, item: String?, values: Map<String, Any>) -> Unit,
)

/** `whatcode.screens`. No Android here. */
object ScreenCalls {

    const val PERMISSION = "ui.screens"
    val PLACES = listOf("top", "bottom", "cover")

    fun run(
        method: String,
        args: Any?,
        plugin: String,
        surface: ScreenSurface?,
        alters: List<String>,
        onAction: (id: String, action: String, item: String?, values: Map<String, Any>) -> Unit,
        done: (ApiResult) -> Unit,
    ) {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        if (surface == null) return done(ApiResult.Err(ApiError.UNAVAILABLE, "Screens cannot be reached here."))
        val number = (map["number"] as? Number)?.toInt()
        val id = (map["id"] as? String)?.takeIf { it.isNotBlank() && it.length <= 64 }
        when (method) {
            "screens.read" -> surface.read(done)
            "screens.press" ->
                if (number == null) done(ApiResult.invalid("\"number\" must be a number.")) else surface.press(number, done)
            "screens.type" -> {
                val text = map["text"] as? String
                if (number == null || text == null || text.length > 10_000) done(ApiResult.invalid("Give \"number\" and \"text\" of up to 10,000 characters."))
                else surface.type(number, text, done)
            }
            "screens.set" -> {
                val screen = map["screen"] as? String ?: "*"
                val place = map["place"] as? String ?: "bottom"
                if (id == null) return done(ApiResult.invalid("\"id\" is 1 to 64 characters."))
                if (place !in PLACES) return done(ApiResult.invalid("\"place\" is one of ${PLACES.joinToString()}."))
                if ("*" !in alters && screen !in alters) return done(ApiResult.invalid("List \"$screen\" under \"alters\" in plugin.json."))
                val parsed = UiParser.parse(map["body"])
                val document = parsed.document ?: return done(ApiResult.invalid(parsed.error ?: "\"body\" is not valid."))
                surface.draw(Drawing(plugin, id, screen, place, document) { a, item, values -> onAction(id, a, item, values) }, done)
            }
            "screens.remove" -> if (id == null) done(ApiResult.invalid("\"id\" is 1 to 64 characters.")) else surface.remove(plugin, id, done)
            else -> done(ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name."))
        }
    }
}
