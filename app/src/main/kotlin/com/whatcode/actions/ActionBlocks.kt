package com.whatcode.actions

/** The words for blocks, and how the old routines map to actions. No Android here (unit tested). */
object ActionBlocks {

    /** A routine was one plain request per line. Null when there is no line to keep. */
    fun fromRoutine(name: String, lines: String): Action? {
        val steps = lines.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .map { Step.Do("ask", mapOf("request" to it), null) }
        if (steps.isEmpty()) return null
        val title = name.trim().take(ActionFormat.MAX_NAME).trim().ifEmpty { "Routine" }
        return Action(title, listOf(Trigger("phrase", mapOf("say" to title))), steps)
    }

    /** The request lines of an action made only of plain requests; null when it has any other block. */
    fun requests(action: Action): List<String>? {
        val lines = action.steps.map { step ->
            if (step !is Step.Do || step.tool != "ask" || step.into != null) return null
            step.args["request"].orEmpty()
        }
        return lines.ifEmpty { null }
    }

    private val SCREEN_TOOLS = setOf("tap", "long_press", "swipe", "scroll", "type", "press")

    /**
     * The blocks and triggers of [action] that need screen control, blocks of the actions it runs included ([find] looks
     * those up). What an "ask the Assistant" block will do is not known before it runs: "ask" stands for "may need it".
     */
    fun screenNeeds(action: Action, find: (String) -> Action?): List<String> {
        val needs = LinkedHashSet<String>()
        action.triggers.map { it.type }.filterTo(needs) { it == "app" || it == "notification" || it == "sms" }
        val seen = HashSet<String>()
        fun walk(steps: List<Step>) {
            for (step in steps) {
                when (step) {
                    is Step.Do -> if (step.tool in SCREEN_TOOLS || step.tool == "ask") needs.add(step.tool)
                    is Step.If -> {
                        step.branches.forEach { walk(it.second) }
                        walk(step.otherwise)
                    }
                    is Step.Repeat -> walk(step.steps)
                    is Step.While -> walk(step.steps)
                    is Step.Each -> walk(step.steps)
                    is Step.Try -> {
                        walk(step.steps)
                        walk(step.failed)
                    }
                    is Step.Run -> if (seen.add(step.action.lowercase())) find(step.action)?.let { walk(it.steps) }
                    else -> Unit
                }
            }
        }
        walk(action.steps)
        return needs.toList()
    }

    /** Whether any block of [action], however deep, does one of [tools]. */
    fun usesTools(action: Action, tools: Set<String>): Boolean {
        fun within(steps: List<Step>): Boolean = steps.any { step ->
            when (step) {
                is Step.Do -> step.tool in tools
                is Step.If -> step.branches.any { within(it.second) } || within(step.otherwise)
                is Step.Repeat -> within(step.steps)
                is Step.While -> within(step.steps)
                is Step.Each -> within(step.steps)
                is Step.Try -> within(step.steps) || within(step.failed)
                else -> false
            }
        }
        return within(action.steps)
    }

    /** [name], or the first of "name 2", "name 3" and so on that [taken] does not hold. */
    fun freeName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        var number = 2
        while (true) {
            val suffix = " ${number++}"
            val next = name.take(ActionFormat.MAX_NAME - suffix.length) + suffix
            if (!taken(next)) return next
        }
    }

    /** One line that says what a block does, from its JSON form. */
    fun describe(step: Map<*, *>): String = when {
        "do" in step -> {
            val args = step["args"] as? Map<*, *>
            val what = if (step["do"] == "ask") "Ask: ${args?.get("request").shown()}"
            else "${step["do"]} ${args?.values?.joinToString().orEmpty()}".trim()
            step["into"]?.let { "$what → $it" } ?: what
        }
        "if" in step -> "If ${condition(step["if"])}"
        "repeat" in step -> "Repeat ${step["repeat"]} times"
        "while" in step -> "While ${condition(step["while"])}"
        "wait" in step -> "Wait ${step["wait"]} seconds"
        "set" in step -> "Set ${step["set"]} to ${step["to"].shown()}"
        "run" in step -> "Run \"${step["run"]}\"" +
            (step["with"] as? Map<*, *>)?.entries?.joinToString(prefix = " with ") { "${it.key}=${it.value}" }.orEmpty() +
            step["into"]?.let { " → $it" }.orEmpty()
        "calc" in step -> "Calculate ${step["calc"]} = ${step["is"].shown()}"
        "each" in step -> "For each ${step["as"].shown()} in ${step["each"]}"
        "try" in step -> "Try" + step["retries"]?.let { ", retrying $it times" }.orEmpty()
        "return" in step -> "Return ${step["return"]}"
        "break" in step -> "Leave the loop"
        "continue" in step -> "Next turn of the loop"
        else -> "Stop"
    }

    fun condition(value: Any?): String {
        val map = value as? Map<*, *> ?: return "?"
        fun joined(key: String, word: String) = (map[key] as? List<*>).orEmpty().joinToString(" $word ") { "(${condition(it)})" }
        return when {
            "ai" in map -> "the Assistant says yes to \"${map["ai"]}\""
            "all" in map -> joined("all", "and")
            "any" in map -> joined("any", "or")
            "not" in map -> "not (${condition(map["not"])})"
            else -> "${map["left"].shown()} ${map["op"]} ${if (map["op"] == "empty") "" else map["right"].shown()}".trim()
        }
    }

    /** What the person is shown before they agree to a drafted action: what starts it, then every step. */
    fun preview(action: Action, temporary: Boolean = false): String {
        val starts = action.triggers.joinToString("\n") { trigger ->
            "   " + trigger.type + trigger.args.entries.joinToString("") { " ${it.key}: ${it.value}" }
        }
        val whenRun = when {
            temporary -> "Runs once, now. It is not saved."
            action.once -> "Runs one time, then deletes itself. Starts on:\n$starts"
            starts.isEmpty() -> "Starts only when you run it."
            else -> "Starts on:\n$starts"
        }
        return "${action.name}\n$whenRun\n\nSteps:\n${outline(action)}"
    }

    /** The whole action as indented lines, shown before the person approves it. */
    fun outline(action: Action): String {
        val out = StringBuilder()
        fun walk(steps: List<*>, depth: Int) {
            for (step in steps.filterIsInstance<Map<*, *>>()) {
                val pad = "   ".repeat(depth)
                out.append(pad).append(describe(step)).append('\n')
                walk((step["then"] as? List<*>).orEmpty(), depth + 1)
                for (other in (step["elif"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()) {
                    out.append(pad).append("Else if ").append(condition(other["if"])).append('\n')
                    walk((other["then"] as? List<*>).orEmpty(), depth + 1)
                }
                val otherwise = (step["else"] as? List<*>).orEmpty()
                if (otherwise.isNotEmpty()) {
                    out.append(pad).append("Else\n")
                    walk(otherwise, depth + 1)
                }
                walk((step["steps"] as? List<*>).orEmpty(), depth + 1)
                walk((step["try"] as? List<*>).orEmpty(), depth + 1)
                val failed = (step["catch"] as? List<*>).orEmpty()
                if (failed.isNotEmpty()) {
                    out.append(pad).append("If it fails\n")
                    walk(failed, depth + 1)
                }
            }
        }
        walk(ActionFormat.toMap(action)["steps"] as List<*>, 0)
        return out.toString().trimEnd()
    }

    private fun Any?.shown(): String = this?.toString() ?: ""
}
