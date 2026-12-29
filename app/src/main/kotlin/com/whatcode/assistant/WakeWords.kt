package com.whatcode.assistant

/** The wake phrases and whether one was said. No Android here (unit tested). */
object WakeWords {

    /** How sure the recogniser must be of each word of a phrase. */
    const val SURE = 0.85

    /** Sounds that are not a phrase, so that a hum or a murmur has something else to be heard as. */
    private val OTHERS = listOf("hmm", "mm", "um", "uh", "ah", "oh")

    private val GAPS = Regex("[^\\p{L}\\p{M}\\p{N}']+")

    fun plain(text: String) = text.lowercase().split(GAPS).filter { it.isNotEmpty() }.joinToString(" ")

    /** [standard] and then the person's own, one for each line or comma. */
    fun phrases(standard: String, own: String): List<String> =
        (listOf(standard) + own.split(',', '\n')).map(::plain).filter { it.isNotEmpty() }.distinct()

    /**
     * What the recogniser listens for. With the phrases alone it takes almost any voiced sound for one of them, so it
     * is also given the single words of the phrases and the sounds people make.
     */
    fun grammar(phrases: List<String>): List<String> =
        (phrases + phrases.flatMap { it.split(' ') } + OTHERS + "[unk]").distinct()

    /** Whether a phrase is in [words], each with how sure the recogniser is of it, and every word of it is sure. */
    fun said(words: List<Pair<String, Double>>, phrases: List<String>): Boolean =
        heard(words.joinToString(" ") { if (it.second >= SURE) it.first else "[unk]" }, phrases)

    fun heard(text: String, phrases: List<String>): Boolean {
        val spaced = " ${plain(text)} "
        return phrases.any { " $it " in spaced }
    }
}
