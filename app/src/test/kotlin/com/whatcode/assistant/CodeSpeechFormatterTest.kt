package com.whatcode.assistant

import com.whatcode.editor.Highlighter
import org.junit.Assert.assertEquals
import org.junit.Test

class CodeSpeechFormatterTest {

    private fun code(heard: String, file: String = "a.kt", line: String = "") =
        CodeSpeechFormatter.format(heard, true, Highlighter.languageFor(file), line)

    @Test
    fun caseCommandsNameThings() {
        assertEquals("userId", code("camel case user id"))
        assertEquals("userId", code("Camel case User ID."))
        assertEquals("get_data", code("snake case get data"))
        assertEquals("UserName", code("pascal case user name"))
        assertEquals("main-menu", code("kebab case main menu"))
        assertEquals("MAX_SIZE", code("constant case max size"))
        assertEquals("userId = 1", code("camel case user id equals 1"))
        assertEquals("userId name", code("camel case user id end case name"))
    }

    @Test
    fun symbolsAreSpacedAsCodeIs() {
        assertEquals("(", code("open paren"))
        assertEquals("print(user.name)", code("print open paren user dot name close paren"))
        assertEquals("if (a == b) {", code("if open paren a double equals b close paren open brace"))
        assertEquals("f(a, b)", code("f open paren a comma b close paren"))
        assertEquals("a\nb", code("a new line b"))
    }

    @Test
    fun quotesKeepTheirWordsAndCloseAcrossUtterances() {
        assertEquals("print(\"Hello World\")", code("print open paren quote Hello World quote close paren"))
        assertEquals("\"", code("quote", line = "x = \"abc"))
        assertEquals(" \"", code("quote", line = "x ="))
    }

    @Test
    fun arrowFollowsTheLanguage() {
        assertEquals("x -> y", code("x arrow y"))
        assertEquals("x => y", code("x arrow y", "a.js"))
        assertEquals("node->next", code("node arrow next", "a.c"))
    }

    @Test
    fun triggerWordsCanBeSaidAsWords() {
        assertEquals("arrow", code("literal arrow"))
        assertEquals("open paren", code("literal open paren"))
        assertEquals("camel case", code("literal camel case"))
        assertEquals("literal", code("literal literal"))
        assertEquals("dotFile", code("camel case literal dot file"))
    }

    @Test
    fun theTextAlreadyThereSetsTheSpace() {
        assertEquals(".size", code("dot size", line = "list"))
        assertEquals("(", code("open paren", line = "print"))
        assertEquals(" (", code("open paren", line = "if"))
        assertEquals(" = 2", code("equals 2", line = "val x"))
        assertEquals("x", code("x", line = "    "))
    }

    @Test
    fun theLanguagesOwnSpellingIsUsed() {
        assertEquals("True", code("true", "a.py"))
    }

    @Test
    fun proseIsTypedAsHeard() {
        val prose = { heard: String, line: String -> CodeSpeechFormatter.format(heard, false, Highlighter.languageFor("a.md"), line) }
        assertEquals("Open paren, please.", prose("Open paren, please.", ""))
        assertEquals(" and more", prose("and more", "Done."))
    }
}
