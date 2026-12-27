package com.whatcode.assistant

import com.whatcode.editor.Lang

/**
 * Turns what the speech recognizer heard into the text to type. Natural prose is typed as heard. Code dictation reads
 * trigger words: "camel case user id" gives `userId`, "open paren" gives `(`, and "literal" types the trigger words
 * that follow it as words. The trigger words are English. No Android here (unit tested).
 */
object CodeSpeechFormatter {

    /** A piece of the output. A space goes between two pieces only when the first allows one after and the second one before. */
    private class Piece(
        val text: String,
        val before: Boolean = true,
        val after: Boolean = true,
        /** A `(` or `[`, which sits right against a name or a closed bracket. */
        val opens: Boolean = false,
        /** A name or a closing bracket. */
        val name: Boolean = false,
    )

    private const val LITERAL = "literal"
    private val END_CASE = listOf("end", "case")

    private fun spaced(text: String) = Piece(text)
    private fun tight(text: String) = Piece(text, before = false, after = false)
    private fun closes(text: String) = Piece(text, before = false, name = true)
    private fun trails(text: String) = Piece(text, before = false)
    private fun leads(text: String) = Piece(text, after = false)
    private fun opener(text: String) = Piece(text, after = false, opens = true)

    private val SYMBOLS: Map<List<String>, Piece> = buildMap {
        fun add(piece: Piece, vararg phrases: String) = phrases.forEach { put(it.split(' '), piece) }
        for (paren in listOf("paren", "parens", "parenthesis", "parentheses")) {
            add(opener("("), "open $paren")
            add(closes(")"), "close $paren")
        }
        add(opener("["), "open bracket", "open square bracket")
        add(closes("]"), "close bracket", "close square bracket")
        add(spaced("{"), "open brace", "open curly brace")
        add(spaced("}"), "close brace", "close curly brace")
        add(tight("<"), "open angle", "open angle bracket")
        add(closes(">"), "close angle", "close angle bracket")
        add(tight("."), "dot", "period")
        add(trails(","), "comma")
        add(trails(":"), "colon")
        add(trails(";"), "semicolon", "semi colon")
        add(trails("?"), "question mark")
        add(spaced("="), "equals", "equals sign")
        add(spaced("=="), "double equals", "equals equals")
        add(spaced("!="), "not equals", "not equal")
        add(spaced("<"), "less than")
        add(spaced(">"), "greater than")
        add(spaced("<="), "less than or equal", "less or equal")
        add(spaced(">="), "greater than or equal", "greater or equal")
        add(spaced("+"), "plus")
        add(spaced("-"), "minus")
        add(spaced("*"), "star", "asterisk", "times")
        add(spaced("/"), "divided by")
        add(spaced("%"), "percent")
        add(spaced("+="), "plus equals")
        add(spaced("-="), "minus equals")
        add(spaced("&&"), "and and", "double ampersand")
        add(spaced("||"), "or or", "double pipe")
        add(spaced("&"), "ampersand")
        add(spaced("|"), "pipe")
        add(spaced("=>"), "fat arrow")
        add(leads("!"), "bang", "exclamation mark")
        add(leads("@"), "at sign")
        add(leads("#"), "hash", "pound sign")
        add(leads("$"), "dollar", "dollar sign")
        add(tight("/"), "slash", "forward slash")
        add(tight("\\"), "backslash", "back slash")
        add(tight("_"), "underscore")
        add(tight("\n"), "new line", "newline")
        add(tight("\t"), "tab key")
        add(tight(" "), "space bar")
    }

    private val QUOTES: Map<List<String>, Char> = mapOf(
        listOf("quote") to '"', listOf("double", "quote") to '"', listOf("single", "quote") to '\'',
        listOf("backtick") to '`', listOf("back", "tick") to '`',
    )

    private val CASES: Map<List<String>, (List<String>) -> String> = buildMap {
        fun capital(word: String) = word.replaceFirstChar(Char::uppercaseChar)
        fun add(join: (List<String>) -> String, vararg phrases: String) = phrases.forEach { put(it.split(' '), join) }
        add({ w -> w.first() + w.drop(1).joinToString("", transform = ::capital) }, "camel case", "camelcase")
        add({ w -> w.joinToString("", transform = ::capital) }, "pascal case")
        add({ w -> w.joinToString("_") }, "snake case")
        add({ w -> w.joinToString("-") }, "kebab case")
        add({ w -> w.joinToString("_").uppercase() }, "constant case")
    }

    private val PHRASES: List<List<String>> =
        (SYMBOLS.keys + QUOTES.keys + CASES.keys + listOf(listOf("arrow"), listOf(LITERAL), END_CASE)).sortedByDescending { it.size }

    /** What "arrow" types in [lang], and whether it is written without spaces, as a member access is. */
    fun arrow(lang: Lang): Pair<String, Boolean> = when (lang.name) {
        "JavaScript", "TypeScript", "Dart", "Scala", "C#" -> "=>" to false
        "C", "C++", "PHP" -> "->" to true
        else -> "->" to false
    }

    /** The text to type for [heard], where [line] is what stands before the cursor on its line. */
    fun format(heard: String, code: Boolean, lang: Lang, line: CharSequence = ""): String {
        val said = heard.trim()
        if (said.isEmpty()) return ""
        if (!code) {
            val last = line.lastOrNull()
            val space = last != null && !last.isWhitespace() && last !in "([{" && said.first().isLetterOrDigit()
            return if (space) " $said" else said
        }
        return join(pieces(said.split(Regex("\\s+")), lang, line), lang, line)
    }

    /** The word without the punctuation that a recognizer may end a sentence with. */
    private fun clean(word: String) = if (word.any { it.isLetterOrDigit() }) word.trimEnd('.', ',', '!', '?') else word

    private fun phraseAt(words: List<String>, at: Int): List<String>? = PHRASES.firstOrNull { phrase ->
        at + phrase.size <= words.size && phrase.indices.all { words[at + it].equals(phrase[it], ignoreCase = true) }
    }

    private fun pieces(raw: List<String>, lang: Lang, line: CharSequence): List<Piece> {
        val words = raw.map(::clean)
        val out = ArrayList<Piece>()
        // Quotes already open on this line are closed by the next "quote", also across two utterances.
        val open = QUOTES.values.toSet().filter { q -> line.count { it == q } % 2 == 1 }.toHashSet()
        var i = 0

        fun plain(word: String) = Piece(spelled(word, lang, open.isNotEmpty()), name = true)

        while (i < words.size) {
            val phrase = phraseAt(words, i)
            if (phrase == null) {
                out.add(plain(words[i++]))
                continue
            }
            i += phrase.size
            val join = CASES[phrase]
            val quote = QUOTES[phrase]
            when {
                phrase == listOf(LITERAL) -> {
                    val next = phraseAt(words, i)?.size ?: 1
                    repeat(next) { if (i < words.size) out.add(plain(words[i++])) }
                }
                join != null -> {
                    val named = ArrayList<String>()
                    while (i < words.size) {
                        val here = phraseAt(words, i)
                        if (here == listOf(LITERAL) && i + 1 < words.size) i++ else if (here != null) break
                        named += words[i++].lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
                    }
                    if (phraseAt(words, i) == END_CASE) i += END_CASE.size
                    if (named.isNotEmpty()) out.add(Piece(join(named), name = true))
                }
                quote != null -> out.add(
                    if (open.remove(quote)) closes(quote.toString()) else leads(quote.toString()).also { open.add(quote) },
                )
                phrase == listOf("arrow") -> arrow(lang).let { (text, member) -> out.add(if (member) tight(text) else spaced(text)) }
                phrase != END_CASE -> out.add(SYMBOLS.getValue(phrase))
            }
        }
        return out
    }

    /** Code is written in small letters unless the language spells the word another way. Text in quotes stays as heard. */
    private fun spelled(word: String, lang: Lang, quoted: Boolean): String {
        if (quoted) return word
        val small = word.lowercase()
        val known = sequenceOf(lang.keywords, lang.controls, lang.constants, lang.types)
        if (known.any { small in it }) return small
        return known.flatMap { it.asSequence() }.firstOrNull { it.equals(small, ignoreCase = true) } ?: small
    }

    private fun join(pieces: List<Piece>, lang: Lang, line: CharSequence): String {
        val out = StringBuilder()
        val last = line.lastOrNull()
        var after = last != null && !last.isWhitespace() && last !in "([{.\"'`_<@#$!\\/"
        var name = last != null && (last.isLetterOrDigit() || last in ")]_")
        var word = line.takeLastWhile { it.isLetter() }.toString()
        for (piece in pieces) {
            // `if (` keeps its space; a call such as `print(` has none.
            val call = piece.opens && name && word !in lang.controls
            if (after && piece.before && !call) out.append(' ')
            out.append(piece.text)
            after = piece.after
            name = piece.name
            word = piece.text
        }
        return out.toString()
    }
}
