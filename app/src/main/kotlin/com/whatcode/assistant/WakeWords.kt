package com.whatcode.assistant

/** The wake phrases and whether one was said. No Android here (unit tested). */
object WakeWords {

    private val GAPS = Regex("[^\\p{L}\\p{M}\\p{N}']+")

    fun plain(text: String) = text.lowercase().split(GAPS).filter { it.isNotEmpty() }.joinToString(" ")

    /** [standard] and then the person's own, one for each line or comma. */
    fun phrases(standard: String, own: String): List<String> =
        (listOf(standard) + own.split(',', '\n')).map(::plain).filter { it.isNotEmpty() }.distinct()

    fun heard(text: String, phrases: List<String>): Boolean {
        val spaced = " ${plain(text)} "
        return phrases.any { " $it " in spaced }
    }
}
