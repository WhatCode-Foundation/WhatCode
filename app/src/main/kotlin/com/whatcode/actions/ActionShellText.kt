package com.whatcode.actions

/** Reads what the shell commands print. No Android here (unit tested). */
object ActionShellText {

    class Node(val words: String, val editable: Boolean, val password: Boolean, val clickable: Boolean, val focused: Boolean, val x: Int, val y: Int)

    class Note(val key: String, val app: String, val title: String, val text: String, val ongoing: Boolean)

    class Sms(val id: Long, val from: String, val text: String)

    private val NODE = Regex("<node\\s([^>]*?)/?>")
    private val ATTRIBUTE = Regex("([\\w-]+)=\"([^\"]*)\"")
    private val BOUNDS = Regex("\\[(-?\\d+),(-?\\d+)]\\[(-?\\d+),(-?\\d+)]")

    private fun plain(text: String) = text.replace("&#10;", "\n").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    /** The things on screen in a "uiautomator dump". */
    fun nodes(xml: String): List<Node> = NODE.findAll(xml).mapNotNull { match ->
        val values = ATTRIBUTE.findAll(match.groupValues[1]).associate { it.groupValues[1] to plain(it.groupValues[2]) }
        val bounds = BOUNDS.find(values["bounds"].orEmpty())?.groupValues?.drop(1)?.map { it.toInt() } ?: return@mapNotNull null
        Node(
            values["text"].orEmpty().ifEmpty { values["content-desc"].orEmpty() }.trim(),
            values["class"].orEmpty().endsWith("EditText"),
            values["password"] == "true",
            values["clickable"] == "true",
            values["focused"] == "true",
            (bounds[0] + bounds[2]) / 2,
            (bounds[1] + bounds[3]) / 2,
        )
    }.toList()

    private val FRONT = Regex("(?:topResumedActivity|mResumedActivity)[=:]\\s*ActivityRecord\\{\\S+ \\S+ ([\\w.]+)/")

    /** The package in front, from "dumpsys activity activities". */
    fun front(dump: String): String? = FRONT.find(dump)?.groupValues?.get(1)

    private val PACKAGE = Regex("pkg=(\\S+)")
    private val KEY = Regex("key=([^\\s:]+)")
    private val FLAGS = Regex("flags=0x([0-9a-fA-F]+)")

    private fun extra(record: String, name: String): String =
        Regex("android\\.$name=\\w*(?:String|CharSequence)\\w* \\((.*)\\)\\s*$", RegexOption.MULTILINE).find(record)?.groupValues?.get(1).orEmpty()

    /** The notifications in the lines of "dumpsys notification --noredact" that name a record, its title, text and flags. */
    fun notes(dump: String): List<Note> = dump.split("NotificationRecord(").drop(1).mapNotNull { record ->
        val head = record.substringBefore('\n')
        val app = PACKAGE.find(head)?.groupValues?.get(1) ?: return@mapNotNull null
        val title = extra(record, "title")
        val text = extra(record, "text")
        val flags = FLAGS.find(record)?.groupValues?.get(1)?.toLongOrNull(16) ?: 0L
        Note(KEY.find(head)?.groupValues?.get(1) ?: app, app, title, text, flags and 2L != 0L)
    }.distinctBy { listOf(it.key, it.title, it.text) }

    private val ROW = Regex("(?m)^Row: \\d+ ")
    private val SMS = Regex("_id=(\\d+), address=(.*?), body=(.*)", RegexOption.DOT_MATCHES_ALL)

    /** The rows of "content query" on the message inbox, with the body asked for last. */
    fun sms(rows: String): List<Sms> = rows.split(ROW).mapNotNull { row ->
        val found = SMS.find(row.trimEnd()) ?: return@mapNotNull null
        Sms(found.groupValues[1].toLong(), found.groupValues[2], found.groupValues[3])
    }
}
