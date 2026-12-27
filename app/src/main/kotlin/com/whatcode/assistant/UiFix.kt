package com.whatcode.assistant

import com.whatcode.plugins.ui.ButtonKind
import com.whatcode.plugins.ui.TextStyle
import com.whatcode.plugins.ui.Tone
import com.whatcode.plugins.ui.UiParser
import kotlin.math.roundToInt

/**
 * Turns the screen a model describes into one that [UiParser] accepts. A plugin is written once and is told its
 * mistakes; a model slips in new ways every time, so what it meant is kept and what cannot be used is corrected or
 * left out. No Android here (unit tested).
 */
class UiFix private constructor() {

    private var nodes = 0
    private val fields = HashSet<String>()

    private fun node(v: Any?, depth: Int): Any? {
        if (v == null || depth > UiParser.MAX_DEPTH || nodes >= UiParser.MAX_NODES) return null
        if (v is List<*>) return node(mapOf("type" to "column", "children" to v), depth)
        nodes++
        if (v !is Map<*, *>) return v.toString().take(UiParser.MAX_TEXT)
        val asked = v["type"].key().orEmpty()
        val type = when {
            asked in UiParser.TYPES -> asked
            asked in ALIASES -> ALIASES.getValue(asked)
            v["children"] != null -> "column"
            v["action"] != null -> "button"
            else -> "text"
        }
        val out = LinkedHashMap<String, Any?>()
        out["type"] = type
        v["tone"].key()?.takeIf { Tone.of(it) != null }?.let { out["tone"] = it }
        val label = words(v, "label", "title", "text")
        when (type) {
            "column", "row", "card" -> {
                whole(v["gap"], 0, UiParser.MAX_GAP)?.let { out["gap"] = it }
                val given = v["children"] ?: v["items"]
                val list = given as? List<*> ?: listOfNotNull(given)
                // A card's title has no place of its own, so it becomes its first line.
                val heading = words(v, "title").takeIf { it.isNotEmpty() }
                    ?.let { mapOf("type" to "text", "text" to it, "style" to "heading") }
                out["children"] = (listOfNotNull(heading) + list).mapNotNull { node(it, depth + 1) }
            }
            "text" -> {
                out["text"] = (v["text"] ?: v["value"] ?: v["label"] ?: v["title"] ?: "").toString().take(UiParser.MAX_TEXT)
                val style = v["style"].key() ?: asked
                if (TextStyle.of(style) != null) out["style"] = style
            }
            "icon" -> {
                out["icon"] = icon(v["icon"] ?: v["name"]) ?: return label
                out["label"] = label
            }
            "button" -> {
                out["label"] = label.ifEmpty { "Button" }
                out["action"] = slug(v["action"] ?: label, "action")
                icon(v["icon"])?.let { out["icon"] = it }
                (v["kind"] ?: v["variant"]).key()?.takeIf { ButtonKind.of(it) != null }?.let { out["kind"] = it }
                flag(v["enabled"])?.let { out["enabled"] = it }
            }
            "input" -> {
                out["id"] = field(v, label, type)
                out["label"] = label
                out["value"] = (v["value"] ?: "").toString().take(MAX_VALUE)
                out["hint"] = words(v, "hint", "placeholder")
                whole(v["lines"] ?: v["rows"], 1, UiParser.MAX_LINES)?.let { out["lines"] = it }
            }
            "switch" -> {
                out["id"] = field(v, label, type)
                out["label"] = label.ifEmpty { "Switch" }
                flag(v["value"] ?: v["checked"])?.let { out["value"] = it }
            }
            "choice" -> {
                val options = (v["options"] as? List<*>).orEmpty().mapNotNull { option(it) }
                    .distinctBy { it["value"] }.take(UiParser.MAX_OPTIONS)
                if (options.isEmpty()) return label
                out["id"] = field(v, label, type)
                out["label"] = label
                out["options"] = options
                v["value"]?.toString()?.takeIf { value -> options.any { it["value"] == value } }?.let { out["value"] = it }
            }
            "list" -> {
                val seen = HashSet<String>()
                val given = (v["items"] ?: v["children"]) as? List<*>
                out["items"] = given.orEmpty().take(UiParser.MAX_ITEMS).mapNotNull { entry(it, seen) }
            }
            "tree" -> out["nodes"] = branch((v["nodes"] ?: v["children"]) as? List<*>, 1, HashSet())
            "progress" -> {
                fraction(v["value"])?.let { out["value"] = it }
                out["label"] = label
            }
            "spacer" -> whole(v["size"], 0, UiParser.MAX_SPACER)?.let { out["size"] = it }
        }
        if (type == "input" || type == "switch" || type == "choice") {
            v["action"]?.let { out["action"] = slug(it, "action") }
        }
        return out
    }

    /** An entry of a list or a tree, with an id no other has; null when there is no room for it. */
    private fun entry(v: Any?, seen: MutableSet<String>): MutableMap<String, Any?>? {
        if (v == null || nodes >= UiParser.MAX_NODES) return null
        nodes++
        val m = v as? Map<*, *> ?: mapOf("title" to v)
        val out = LinkedHashMap<String, Any?>()
        out["id"] = unique(slug(m["id"], "item"), seen)
        out["title"] = words(m, "title", "label", "text", "name").ifEmpty { "Item" }
        out["subtitle"] = (m["subtitle"] ?: m["description"] ?: "").toString().take(UiParser.MAX_LABEL * 2)
        icon(m["icon"])?.let { out["icon"] = it }
        m["action"]?.let { out["action"] = slug(it, "action") }
        return out
    }

    private fun branch(list: List<*>?, level: Int, seen: MutableSet<String>): List<Any?> {
        if (level > UiParser.MAX_TREE_DEPTH) return emptyList()
        return list.orEmpty().mapNotNull { v ->
            val out = entry(v, seen)
            if (out != null) {
                val m = v as? Map<*, *>
                flag(m?.get("expanded"))?.let { out["expanded"] = it }
                out["children"] = branch(m?.get("children") as? List<*>, level + 1, seen)
            }
            out
        }
    }

    private fun option(v: Any?): Map<String, String>? {
        val m = v as? Map<*, *>
        val given = (if (m != null) m["value"] ?: m["label"] else v) ?: return null
        val value = UiParser.clean(given.toString().take(UiParser.MAX_LABEL))
        val label = if (m != null) words(m, "label", "title") else ""
        return mapOf("value" to value, "label" to label.ifEmpty { line(value).ifEmpty { "Option" } })
    }

    private fun field(m: Map<*, *>, label: String, type: String) = unique(slug(m["id"] ?: m["name"] ?: label, type), fields)

    private fun unique(wanted: String, taken: MutableSet<String>): String {
        var name = wanted
        var n = 2
        while (!taken.add(name)) name = "$wanted-${n++}"
        return name
    }

    /** A short name made from [v], as ids and actions must be. */
    private fun slug(v: Any?, otherwise: String): String =
        v?.toString().orEmpty().replace(NOT_IN_NAME, "-").trim('-', '.', '_', ':').take(48).ifEmpty { otherwise }

    private fun line(s: String): String = UiParser.clean(s, multiline = false).trim().take(UiParser.MAX_LABEL)

    private fun words(m: Map<*, *>, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> m[key]?.let { line(it.toString()) }?.takeIf(String::isNotEmpty) }.orEmpty()

    private fun Any?.key(): String? = (this as? String)?.trim()?.lowercase()

    private fun icon(v: Any?): String? = v.key()?.replace('-', '_')?.takeIf { it in UiParser.ICONS }

    private fun number(v: Any?): Double? =
        ((v as? Number)?.toDouble() ?: (v as? String)?.trim()?.removeSuffix("%")?.toDoubleOrNull())?.takeIf { it.isFinite() }

    private fun whole(v: Any?, min: Int, max: Int): Int? = number(v)?.roundToInt()?.coerceIn(min, max)

    /** 0 to 1, from a fraction or from a percentage. */
    private fun fraction(v: Any?): Double? {
        val n = number(v) ?: return null
        val percent = n > 1 || (v as? String)?.trim()?.endsWith("%") == true
        return (if (percent) n / 100 else n).coerceIn(0.0, 1.0)
    }

    private fun flag(v: Any?): Boolean? = when (v) {
        is Boolean -> v
        "true" -> true
        "false" -> false
        else -> null
    }

    companion object {
        private const val MAX_VALUE = 10_000
        private val NOT_IN_NAME = Regex("[^A-Za-z0-9_.:-]+")

        private val ALIASES = mapOf(
            "container" to "column", "view" to "column", "vstack" to "column", "box" to "column", "screen" to "column",
            "hstack" to "row", "label" to "text", "title" to "text", "heading" to "text", "caption" to "text",
            "textfield" to "input", "textinput" to "input", "text_input" to "input", "textarea" to "input",
            "toggle" to "switch", "checkbox" to "switch", "select" to "choice", "dropdown" to "choice", "radio" to "choice",
            "separator" to "divider", "progressbar" to "progress", "progress_bar" to "progress",
        )

        /** [value] corrected, or null when nothing of it can be shown. */
        fun fix(value: Any?): Any? {
            val map = value as? Map<*, *>
            // The screen is sometimes wrapped, as a plugin's is in "body".
            val inner = if (map != null && "type" !in map && "children" !in map) map["body"] ?: map["root"] ?: map["ui"] else null
            return UiFix().node(inner ?: value, 0)
        }
    }
}
