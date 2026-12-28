package com.whatcode.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class RepliesTest {

    private fun call(json: String) = Protocol.parse(json).calls.single()

    @Test
    fun argumentsAreReadInTheShapesModelsSendThem() {
        for (json in listOf(
            """{"say":"","actions":[{"tool":"read_file","arguments":{"path":"index.html"}}]}""",
            """{"say":"","actions":[{"tool":"read_file","path":"index.html"}]}""",
            """{"say":"","actions":[{"name":"read_file","parameters":{"file_path":"index.html"}}]}""",
            """{"say":"","actions":[{"tool":"read_file","args":"{\"path\":\"@index.html\"}"}]}""",
            """{"tool":"read_file","args":{"path":"index.html"}}""",
        )) {
            assertEquals(json, "index.html", call(json).arg("path"))
        }
        assertEquals("ls", call("""{"say":"","actions":[{"tool":"run_command","cmd":"ls"}]}""").arg("command"))
    }

    @Test
    fun aTaskListOfObjectsIsReadAsMarkedLines() {
        val reply = """{"say":"","actions":[{"tool":"todo_write","args":{"todos":[
            {"content":"Add a page","status":"completed"},
            {"content":"Write questions","status":"in_progress"},
            {"content":"Check files","status":" "},
            "[x] Plain line"]}}]}"""
        assertEquals("[x] Add a page\n[~] Write questions\n[ ] Check files\n[x] Plain line", call(reply).arg("todos"))
    }

    @Test
    fun lineBreaksInsideStringsAreAccepted() {
        val reply = "{\"say\":\"\",\"actions\":[{\"tool\":\"write_file\",\"args\":{\"path\":\"a.css\",\"content\":\"a {\n\tb: c;\n}\"}}]}"
        assertEquals("a {\n\tb: c;\n}", call(reply).arg("content"))
    }

    @Test
    fun aReplyStillArrivingIsShownAsWords() {
        assertEquals("Hello\nthere \"you", Replies.preview("""{"say": "Hello\nthere \"you"""))
        assertEquals("", Replies.preview("""{"actions": [{"tool""""))
        assertEquals("Plain words", Replies.preview("Plain words"))
        assertEquals("I will edit it.", Replies.preview("""I will edit it. {"actions": [{"tool": "edit_file", "args": {"new": "a\n"""))
        assertEquals("Done", Replies.preview("""thinking</think>{"say": "Done"}"""))
        assertEquals("Now.", Replies.preview("""Now.<tool_call>{"name": "edit_file"}"""))
        assertEquals("Write(style.css)", Replies.writing("""{"say":"","actions":[{"tool":"write_file","args":{"path":"style.css","content":"bo"""))
    }

    @Test
    fun markdownIsReadIntoBlocksAndRuns() {
        val blocks = Markdown.blocks("# Title\n\n1. one\n- two\n\n| a | b |\n|---|---|\n| 1 | 2 |\n```js\nx()\n")
        assertEquals(
            listOf(
                Markdown.Block.Heading(1, "Title"),
                Markdown.Block.Item(0, "1.", "one"),
                Markdown.Block.Item(0, "•", "two"),
                Markdown.Block.Table(listOf(listOf("a", "b"), listOf("1", "2"))),
                Markdown.Block.Code("js", "x()\n"),
            ),
            blocks,
        )
        val rich = Markdown.inline("**bold** and `a*b` in my__name__")
        assertEquals("bold and a*b in my__name__", rich.text)
        assertEquals(listOf(Markdown.Style.BOLD, Markdown.Style.CODE), rich.spans.map { it.style })
    }

    @Test
    fun aReplyCutBeforeItsEndIsBrokenAndNotShown() {
        val reply = Protocol.parse("""{"say":"","actions":[{"tool":"write_file","args":{"path":"a.js","content":"let a""")
        assertEquals(true, reply.broken)
        assertEquals("", reply.say)
    }
}
