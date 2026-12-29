package com.whatcode.actions

/** What the runner needs from the phone. No Android here (unit tested). */
interface ActionHost {
    /** Does one thing and gives back its result. Throws with words for the person when it cannot. */
    fun perform(tool: String, args: Map<String, String>): String

    /** The model's yes or no to [question]. */
    fun judge(question: String): Boolean

    /** A value of the phone, such as "battery" or "time"; null when there is no such value. */
    fun value(name: String): String?

    /** The action of that [name], only if the person approved it as it is now. */
    fun approved(name: String): Action?

    fun sleep(millis: Long)
    fun stopped(): Boolean

    /** Asked before each block, with its words; false stops the run. A test run uses this. */
    fun step(label: String): Boolean = true
}

/** How one run went, step by step. */
class RunResult(val ok: Boolean, val log: List<String>, val returned: String? = null)

/** How far a run may go; 0 is no limit. */
data class ActionLimits(val steps: Int = 500, val loops: Int = 100, val depth: Int = 5, val waitSeconds: Int = 3600)

/**
 * Runs an action. Text that came from outside (web pages, the model, notifications, other apps) is marked, and such
 * text never becomes part of a command: see [COMMAND_TOOLS].
 */
class ActionRunner(private val host: ActionHost, private val limits: ActionLimits = ActionLimits()) {

    private class Halt : RuntimeException()
    private class Failed(message: String) : RuntimeException(message)
    private class Limit(message: String) : RuntimeException(message)
    private class Leave : RuntimeException()
    private class Next : RuntimeException()
    private class Returned(val value: String, val fromOutside: Boolean) : RuntimeException()

    private val values = HashMap<String, String>()
    private val outside = HashSet<String>()
    private val log = ArrayList<String>()
    private var count = 0L

    private fun over(value: Long, limit: Int) = limit > 0 && value > limit

    private fun counted() {
        if (over(++count, limits.steps)) throw Limit("More than ${limits.steps} steps, so it was stopped.")
    }

    /** Only the newest lines are kept, so that an endless loop cannot fill the memory. */
    private fun note(line: String) {
        if (log.size >= MAX_LOG) log.subList(0, MAX_LOG / 2).clear()
        log.add(line)
    }

    /** [given] are values that the trigger brings, such as a notification's text; all count as outside text. */
    fun run(action: Action, given: Map<String, String> = emptyMap()): RunResult {
        values.putAll(given)
        outside.addAll(given.keys)
        return try {
            steps(action.steps, listOf(action.name))
            RunResult(true, log)
        } catch (e: Returned) {
            RunResult(true, log, e.value)
        } catch (_: Leave) {
            RunResult(true, log)
        } catch (_: Next) {
            RunResult(true, log)
        } catch (_: Halt) {
            note("Stopped.")
            RunResult(true, log)
        } catch (e: Exception) {
            note("Failed: ${e.message}")
            RunResult(false, log)
        }
    }

    private fun steps(steps: List<Step>, chain: List<String>) {
        for (step in steps) {
            if (host.stopped()) throw Halt()
            counted()
            if (!host.step(ActionBlocks.describe(ActionFormat.stepMap(step)))) throw Halt()
            step(step, chain)
        }
    }

    private fun step(step: Step, chain: List<String>) {
        when (step) {
            is Step.Do -> perform(step)
            is Step.If -> steps(step.branches.firstOrNull { holds(it.first) }?.second ?: step.otherwise, chain)
            is Step.Repeat -> {
                val times = fill(step.times).toDoubleOrNull()?.toInt() ?: throw Failed("\"${step.times}\" is not a number.")
                val most = if (limits.loops > 0) limits.loops else Int.MAX_VALUE
                repeat(times.coerceIn(0, most)) {
                    if (host.stopped()) throw Halt()
                    if (!turn(step.steps, chain)) return
                }
            }
            is Step.While -> {
                var turns = 0L
                while (holds(step.condition)) {
                    if (over(++turns, limits.loops)) throw Limit("A loop ran ${limits.loops} times, so it was stopped.")
                    // Counted too, so that a loop with nothing in it ends.
                    counted()
                    if (host.stopped()) throw Halt()
                    if (!turn(step.steps, chain)) return
                }
            }
            is Step.Wait -> {
                val seconds = fill(step.seconds).toDoubleOrNull() ?: throw Failed("\"${step.seconds}\" is not a number.")
                note("Wait $seconds s")
                var left = (seconds.coerceIn(0.0, if (limits.waitSeconds > 0) limits.waitSeconds.toDouble() else Double.MAX_VALUE) * 1000).toLong()
                while (left > 0) {
                    if (host.stopped()) throw Halt()
                    val part = minOf(left, 500L)
                    host.sleep(part)
                    left -= part
                }
            }
            is Step.Set -> {
                val fromOutside = tainted(step.value)
                values[step.name] = fill(step.value)
                mark(step.name, fromOutside)
            }
            is Step.Run -> {
                if (step.action in chain) throw Failed("\"${step.action}\" would call itself.")
                if (limits.depth > 0 && chain.size >= limits.depth) throw Failed("Actions call each other too deeply.")
                val next = host.approved(step.action) ?: throw Failed("\"${step.action}\" is missing or not approved.")
                note("Run ${next.name}")
                call(step, next, chain)
            }
            is Step.Calc -> {
                val fromOutside = tainted(step.expression)
                values[step.name] = ActionMath.value(fill(step.expression))
                mark(step.name, fromOutside)
            }
            is Step.Each -> {
                val fromOutside = tainted(step.list)
                var turns = 0L
                for (item in items(fill(step.list))) {
                    if (over(++turns, limits.loops)) throw Limit("A loop ran ${limits.loops} times, so it was stopped.")
                    counted()
                    if (host.stopped()) throw Halt()
                    values[step.name] = item
                    mark(step.name, fromOutside)
                    if (!turn(step.steps, chain)) return
                }
            }
            is Step.Try -> attempt(step, chain)
            is Step.Return -> throw Returned(fill(step.value), tainted(step.value))
            Step.Break -> throw Leave()
            Step.Continue -> throw Next()
            Step.Stop -> throw Halt()
        }
    }

    private fun tainted(text: String) = used(text).any { it in outside }

    private fun mark(name: String, fromOutside: Boolean) {
        if (fromOutside) outside.add(name) else outside.remove(name)
    }

    /** One turn of a loop; false when a "break" ends it. */
    private fun turn(steps: List<Step>, chain: List<String>): Boolean = try {
        steps(steps, chain)
        true
    } catch (_: Next) {
        true
    } catch (_: Leave) {
        false
    }

    /** A list is a JSON array, or one item on each line. */
    private fun items(text: String): List<String> {
        if (text.trimStart().startsWith("[")) {
            val read = runCatching { com.whatcode.lsp.Json.parse(text) }.getOrNull() as? List<*>
            if (read != null) return read.map { if (it is Double && it == it.toLong().toDouble()) it.toLong().toString() else it.toString() }
        }
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun attempt(step: Step.Try, chain: List<String>) {
        var left = fill(step.retries).toDoubleOrNull()?.toInt() ?: 0
        while (true) {
            if (host.stopped()) throw Halt()
            try {
                steps(step.steps, chain)
                return
            } catch (e: Exception) {
                if (e is Halt || e is Limit || e is Leave || e is Next || e is Returned) throw e
                if (left-- > 0) {
                    counted()
                    note("Trying again: ${e.message}")
                    continue
                }
                values["error"] = e.message.orEmpty()
                outside.add("error")
                note("Caught: ${e.message}")
                steps(step.failed, chain)
                return
            }
        }
    }

    /** Runs another action with the values passed to it, which are taken back afterwards. */
    private fun call(step: Step.Run, next: Action, chain: List<String>) {
        val passed = step.args.mapValues { fill(it.value) to tainted(it.value) }
        val before = passed.keys.associateWith { values[it] to (it in outside) }
        for ((name, value) in passed) {
            values[name] = value.first
            mark(name, value.second)
        }
        var result = ""
        var fromOutside = false
        try {
            steps(next.steps, chain + next.name)
        } catch (e: Returned) {
            result = e.value
            fromOutside = e.fromOutside
        } catch (_: Leave) {
        } catch (_: Next) {
        } finally {
            for ((name, old) in before) {
                val value = old.first
                if (value == null) values.remove(name) else values[name] = value
                mark(name, old.second)
            }
        }
        step.into?.let {
            values[it] = result
            mark(it, fromOutside)
        }
    }

    private fun perform(step: Step.Do) {
        val guarded = if (step.tool in COMMAND_TOOLS) step.args.values else listOfNotNull(GUARDED[step.tool]?.let { step.args[it] })
        if (guarded.any { tainted(it) }) {
            throw Failed("Text from outside is never put into a command.")
        }
        // A request with outside text in it is only answered, never acted on.
        val tool = if (step.tool == "ask" && step.args.values.any { text -> used(text).any { it in outside } }) "ai" else step.tool
        val args = step.args.mapValues { fill(it.value) }
        val chosenFromOutside = step.tool == "choose" && step.args.values.any { tainted(it) }
        val result = host.perform(tool, if (tool == "ai" && step.tool == "ask") mapOf("prompt" to args["request"].orEmpty()) else args)
        note(step.tool + if (result.isEmpty()) "" else ": " + result.take(MAX_SHOWN))
        step.into?.let {
            values[it] = result
            mark(it, step.tool in OUTSIDE_TOOLS || chosenFromOutside)
        }
    }

    private fun holds(condition: Condition): Boolean = when (condition) {
        is Condition.Compare -> compare(fill(condition.left), condition.op, fill(condition.right))
        is Condition.Ai -> host.judge(fill(condition.question)).also { note("Asked: ${condition.question} -> ${if (it) "yes" else "no"}") }
        is Condition.All -> condition.of.all(::holds)
        is Condition.Any -> condition.of.any(::holds)
        is Condition.Not -> !holds(condition.of)
    }

    private fun compare(left: String, op: String, right: String): Boolean {
        val a = left.trim().toDoubleOrNull()
        val b = right.trim().toDoubleOrNull()
        val order = if (a != null && b != null) a.compareTo(b) else left.trim().compareTo(right.trim(), ignoreCase = true)
        return when (op) {
            "=" -> order == 0
            "!=" -> order != 0
            "<" -> order < 0
            "<=" -> order <= 0
            ">" -> order > 0
            ">=" -> order >= 0
            "contains" -> left.contains(right, ignoreCase = true)
            "starts" -> left.startsWith(right, ignoreCase = true)
            "ends" -> left.endsWith(right, ignoreCase = true)
            "empty" -> left.isBlank()
            else -> false
        }
    }

    private fun used(text: String): List<String> = NAME.findAll(text).map { it.groupValues[1] }.toList()

    /** Puts values in place of {name}. A name that is not known stays as written. */
    private fun fill(text: String): String = NAME.replace(text) { values[it.groupValues[1]] ?: host.value(it.groupValues[1]) ?: it.value }

    companion object {
        private const val MAX_SHOWN = 200
        private const val MAX_LOG = 200
        private val NAME = Regex("\\{([A-Za-z_][A-Za-z0-9_]*)\\}")

        /** Tools whose arguments decide what is run or pressed. */
        val COMMAND_TOOLS = setOf("termux", "tap", "long_press")

        /** The one argument of other tools that decides what is touched or where data goes. */
        private val GUARDED = mapOf(
            "file_read" to "path", "file_write" to "path", "file_append" to "path", "file_delete" to "path",
            "file_list" to "path", "http" to "url",
        )

        /** Tools whose results are written by someone else. */
        val OUTSIDE_TOOLS = setOf("web", "ai", "ask", "termux", "read_screen", "file_read", "file_list", "clipboard", "http")
    }
}
