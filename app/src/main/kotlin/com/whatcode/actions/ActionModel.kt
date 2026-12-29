package com.whatcode.actions

import com.whatcode.lsp.Json
import java.security.MessageDigest

/** An action the person built: what starts it and what it does. No Android here (unit tested). */
data class Action(val name: String, val triggers: List<Trigger>, val steps: List<Step>, val once: Boolean = false)

/** [type] is one of [ActionFormat.TRIGGERS]. */
data class Trigger(val type: String, val args: Map<String, String> = emptyMap())

sealed class Step {
    /** Something the phone does. The result is kept in the variable [into], when one is named. */
    data class Do(val tool: String, val args: Map<String, String>, val into: String?) : Step()

    /** The first branch whose condition holds runs; [otherwise] runs when none does. */
    data class If(val branches: List<Pair<Condition, List<Step>>>, val otherwise: List<Step>) : Step()
    data class Repeat(val times: String, val steps: List<Step>) : Step()
    data class While(val condition: Condition, val steps: List<Step>) : Step()
    data class Wait(val seconds: String) : Step()
    data class Set(val name: String, val value: String) : Step()
    data class Run(val action: String, val args: Map<String, String> = emptyMap(), val into: String? = null) : Step()
    data class Calc(val name: String, val expression: String) : Step()
    data class Each(val list: String, val name: String, val steps: List<Step>) : Step()

    /** [steps] are tried, again up to [retries] times; [failed] runs when the last try fails too. */
    data class Try(val steps: List<Step>, val failed: List<Step>, val retries: String) : Step()
    data class Return(val value: String) : Step()
    object Break : Step()
    object Continue : Step()
    object Stop : Step()
}

sealed class Condition {
    data class Compare(val left: String, val op: String, val right: String) : Condition()

    /** A question in plain words that the model answers with yes or no. */
    data class Ai(val question: String) : Condition()
    data class All(val of: List<Condition>) : Condition()
    data class Any(val of: List<Condition>) : Condition()
    data class Not(val of: Condition) : Condition()
}

/** Reads and writes actions as JSON, which is also what the text editor shows and what is exported. */
object ActionFormat {
    class Invalid(message: String) : Exception(message)

    val OPERATORS = listOf("=", "!=", "<", "<=", ">", ">=", "contains", "starts", "ends", "empty")
    val TRIGGERS = listOf("phrase", "button", "time", "battery", "charging", "wifi", "bluetooth", "notification", "app", "at", "sun", "unlock", "boot", "headphones", "location", "call", "sms")
    const val MAX_NAME = 60
    private const val MAX_NESTING = 12

    fun parse(text: String): Action {
        val root = try {
            Json.parse(text)
        } catch (e: Json.ParseException) {
            throw Invalid("Not valid JSON: ${e.message}")
        }
        return read(root)
    }

    fun read(value: kotlin.Any?): Action {
        val map = value as? Map<*, *> ?: throw Invalid("An action is an object with a name and steps.")
        val name = text(map["name"]).trim()
        if (name.isEmpty() || name.length > MAX_NAME) throw Invalid("Give the action a name of at most $MAX_NAME characters.")
        val triggers = list(map["triggers"]).map { entry ->
            val trigger = entry as? Map<*, *> ?: throw Invalid("A trigger is an object with a type.")
            val type = text(trigger["type"])
            if (type !in TRIGGERS) throw Invalid("A trigger is one of: ${TRIGGERS.joinToString()}.")
            Trigger(type, strings(trigger - "type"))
        }
        return Action(name, triggers, steps(map["steps"], 0), text(map["once"]) == "true")
    }

    private fun steps(value: kotlin.Any?, depth: Int): List<Step> {
        if (depth > MAX_NESTING) throw Invalid("Too many blocks inside each other.")
        return list(value).map { step(it, depth) }
    }

    private fun step(value: kotlin.Any?, depth: Int): Step {
        val map = value as? Map<*, *> ?: throw Invalid("Each step is an object.")
        return when {
            "do" in map -> Step.Do(
                text(map["do"]), strings(map["args"] as? Map<*, *> ?: emptyMap<String, String>()),
                text(map["into"]).ifEmpty { null },
            )
            "if" in map -> {
                val first = condition(map["if"], 0) to steps(map["then"], depth + 1)
                val others = list(map["elif"]).map { entry ->
                    val branch = entry as? Map<*, *> ?: throw Invalid("Each elif has an if and a then.")
                    condition(branch["if"], 0) to steps(branch["then"], depth + 1)
                }
                Step.If(listOf(first) + others, steps(map["else"], depth + 1))
            }
            "repeat" in map -> Step.Repeat(text(map["repeat"]), steps(map["steps"], depth + 1))
            "while" in map -> Step.While(condition(map["while"], 0), steps(map["steps"], depth + 1))
            "wait" in map -> Step.Wait(text(map["wait"]))
            "set" in map -> Step.Set(text(map["set"]), text(map["to"]))
            "run" in map -> Step.Run(
                text(map["run"]), strings(map["with"] as? Map<*, *> ?: emptyMap<String, String>()),
                text(map["into"]).ifEmpty { null },
            )
            "calc" in map -> Step.Calc(text(map["calc"]), text(map["is"]))
            "each" in map -> Step.Each(text(map["each"]), text(map["as"]).ifEmpty { "item" }, steps(map["steps"], depth + 1))
            "try" in map -> Step.Try(steps(map["try"], depth + 1), steps(map["catch"], depth + 1), text(map["retries"]))
            "return" in map -> Step.Return(text(map["return"]))
            "break" in map -> Step.Break
            "continue" in map -> Step.Continue
            "stop" in map -> Step.Stop
            else -> throw Invalid("A step has one of: do, if, repeat, while, wait, set, run, calc, each, try, return, break, continue, stop.")
        }
    }

    private fun condition(value: kotlin.Any?, depth: Int): Condition {
        if (depth > MAX_NESTING) throw Invalid("Too many conditions inside each other.")
        val map = value as? Map<*, *> ?: throw Invalid("A condition is an object.")
        return when {
            "ai" in map -> Condition.Ai(text(map["ai"]))
            "all" in map -> Condition.All(list(map["all"]).map { condition(it, depth + 1) })
            "any" in map -> Condition.Any(list(map["any"]).map { condition(it, depth + 1) })
            "not" in map -> Condition.Not(condition(map["not"], depth + 1))
            "op" in map -> {
                val op = text(map["op"])
                if (op !in OPERATORS) throw Invalid("op is one of: ${OPERATORS.joinToString()}.")
                Condition.Compare(text(map["left"]), op, text(map["right"]))
            }
            else -> throw Invalid("A condition has op, ai, all, any or not.")
        }
    }

    private fun list(value: kotlin.Any?): List<kotlin.Any?> = when (value) {
        null -> emptyList()
        is List<*> -> value
        else -> throw Invalid("Expected a list.")
    }

    private fun text(value: kotlin.Any?): String = when (value) {
        null -> ""
        is Double -> if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
        else -> value.toString()
    }

    private fun strings(map: Map<*, *>): Map<String, String> = map.entries.associate { it.key.toString() to text(it.value) }

    fun toMap(action: Action): Map<String, kotlin.Any> = linkedMapOf<String, kotlin.Any>(
        "name" to action.name,
        "triggers" to action.triggers.map { linkedMapOf<String, kotlin.Any>("type" to it.type).apply { putAll(it.args) } },
        "steps" to action.steps.map(::write),
    ).apply { if (action.once) put("once", true) }

    fun write(action: Action): String = Json.write(toMap(action))

    fun stepMap(step: Step): Map<String, kotlin.Any> = write(step)

    private fun write(step: Step): Map<String, kotlin.Any> = when (step) {
        is Step.Do -> linkedMapOf<String, kotlin.Any>("do" to step.tool, "args" to step.args).apply { step.into?.let { put("into", it) } }
        is Step.If -> linkedMapOf<String, kotlin.Any>(
            "if" to write(step.branches[0].first),
            "then" to step.branches[0].second.map(::write),
            "elif" to step.branches.drop(1).map { mapOf("if" to write(it.first), "then" to it.second.map(::write)) },
            "else" to step.otherwise.map(::write),
        )
        is Step.Repeat -> linkedMapOf("repeat" to step.times, "steps" to step.steps.map(::write))
        is Step.While -> linkedMapOf("while" to write(step.condition), "steps" to step.steps.map(::write))
        is Step.Wait -> mapOf("wait" to step.seconds)
        is Step.Set -> linkedMapOf("set" to step.name, "to" to step.value)
        is Step.Run -> linkedMapOf<String, kotlin.Any>("run" to step.action).apply {
            if (step.args.isNotEmpty()) put("with", step.args)
            step.into?.let { put("into", it) }
        }
        is Step.Calc -> linkedMapOf("calc" to step.name, "is" to step.expression)
        is Step.Each -> linkedMapOf("each" to step.list, "as" to step.name, "steps" to step.steps.map(::write))
        is Step.Try -> linkedMapOf<String, kotlin.Any>("try" to step.steps.map(::write), "catch" to step.failed.map(::write)).apply {
            if (step.retries.isNotEmpty()) put("retries", step.retries)
        }
        is Step.Return -> mapOf("return" to step.value)
        Step.Break -> mapOf("break" to true)
        Step.Continue -> mapOf("continue" to true)
        Step.Stop -> mapOf("stop" to true)
    }

    private fun write(condition: Condition): Map<String, kotlin.Any> = when (condition) {
        is Condition.Compare -> linkedMapOf("left" to condition.left, "op" to condition.op, "right" to condition.right)
        is Condition.Ai -> mapOf("ai" to condition.question)
        is Condition.All -> mapOf("all" to condition.of.map { write(it) })
        is Condition.Any -> mapOf("any" to condition.of.map { write(it) })
        is Condition.Not -> mapOf("not" to write(condition.of))
    }

    /** Changes when anything in the action does. An action runs only while its approved fingerprint matches. */
    fun fingerprint(action: Action): String =
        MessageDigest.getInstance("SHA-256").digest(write(action).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
