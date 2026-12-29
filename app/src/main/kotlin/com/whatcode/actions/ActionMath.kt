package com.whatcode.actions

import kotlin.math.*

/** The arithmetic of a "calc" block. No Android here (unit tested). */
object ActionMath {

    fun value(expression: String): String {
        val result = Reader(expression.replace(" ", "")).whole()
        require(!result.isNaN() && !result.isInfinite()) { "\"$expression\" has no number as its result." }
        return if (result == floor(result) && abs(result) < 1e15) result.toLong().toString() else result.toString()
    }

    private class Reader(val text: String) {
        var at = 0

        fun whole(): Double = sum().also { require(at == text.length) { "Cannot calculate \"$text\"." } }

        private fun take(c: Char): Boolean = (at < text.length && text[at] == c).also { if (it) at++ }

        private fun sum(): Double {
            var value = product()
            while (true) value = if (take('+')) value + product() else if (take('-')) value - product() else return value
        }

        private fun product(): Double {
            var value = signed()
            while (true) {
                value = if (take('*')) value * signed() else if (take('/')) value / signed() else if (take('%')) value % signed() else return value
            }
        }

        private fun signed(): Double = if (take('-')) -signed() else if (take('+')) signed() else power()

        private fun power(): Double {
            val base = atom()
            return if (take('^')) base.pow(signed()) else base
        }

        private fun atom(): Double {
            if (take('(')) return sum().also { require(take(')')) { "A bracket is not closed in \"$text\"." } }
            val from = at
            if (at < text.length && text[at].isLetter()) {
                while (at < text.length && text[at].isLetter()) at++
                val name = text.substring(from, at).lowercase()
                require(take('(')) { "\"$name\" is not a number." }
                val args = arrayListOf(sum())
                while (take(',')) args.add(sum())
                require(take(')')) { "A bracket is not closed in \"$text\"." }
                return call(name, args)
            }
            while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
            return requireNotNull(text.substring(from, at).toDoubleOrNull()) { "Cannot calculate \"$text\"." }
        }

        private fun call(name: String, args: List<Double>): Double = when (name) {
            "round" -> round(args[0])
            "floor" -> floor(args[0])
            "ceil" -> ceil(args[0])
            "abs" -> abs(args[0])
            "sqrt" -> sqrt(args[0])
            "min" -> args.minOf { it }
            "max" -> args.maxOf { it }
            "random" -> {
                require(args.size == 2 && args[0] <= args[1]) { "random needs a lowest and a highest number." }
                (args[0].toLong()..args[1].toLong()).random().toDouble()
            }
            else -> throw IllegalArgumentException("There is no function called $name.")
        }
    }
}
