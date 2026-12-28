package com.whatcode.assistant

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread

/** One action that is ready: what will happen, in words for the person, and the code that does it. */
class Step(
    val kind: ActionKind,
    val title: String,
    /** Exactly what will happen: the whole command, code or content. */
    val detail: String,
    /** Where on screen the action lands, so that it can be pointed out while asking. */
    val target: Box? = null,
    val run: () -> String,
) {
    /** Needs no question: it only reads what ships with the app. */
    var free = false
}

/** A tool that cannot be used as asked; the words go back to the model. */
class ToolError(message: String) : Exception(message)

/** The things the engine needs from the app. All of them may block; [ask] returns DENY when the task is stopped. */
interface Stage {
    fun plan(call: ToolCall): Step
    fun ask(step: Step): Decision
    fun model(messages: List<ChatMessage>): Answer
    fun say(text: String)
    fun working(title: String)

    /** A reply could not be used, so the model is asked again. [cut] when it ran out of room. */
    fun retrying(cut: Boolean) {}

    /** An action has ended, or was refused. */
    fun did(call: ToolCall, result: String, ok: Boolean) {}

    /** Reasoning or thinking produced by the model before its reply. */
    fun think(text: String) {}

    /** Called after each model round with its number, max rounds, and optional token usage. */
    fun roundUsage(round: Int, maxRounds: Int, usage: TokenUsage?) {}

    /** Base64 data URLs of screenshots queued during the last round's tool calls (for vision-capable models). */
    fun pendingImages(): List<String> = emptyList()

    /** Sends a request whose words are only used by the app, such as summing up the conversation. */
    fun summarize(messages: List<ChatMessage>): String = model(messages).text

    /** The conversation so far, without the system message, to be kept for the next request. */
    fun remember(messages: List<ChatMessage>) {}

    /** One answer per question, empty for a skipped one; null when they could not be asked or the task was stopped. */
    fun questions(questions: List<UserQuestion>): List<String>? = null

    /** How many helpers may run at the same time. */
    val helperLimit: Int get() = 1

    /**
     * What arrived since the last call and belongs in the next message: words the person sent while the task ran, and
     * notices from the app. Each block says which it is.
     */
    fun incoming(): List<String> = emptyList()
}

/**
 * One request from start to end: ask the model, then for each action ask the person (unless that type is automatic),
 * run it, and give the result back. Nothing runs without a yes, and nothing runs after [stop]. No Android here
 * (unit tested).
 */
class Engine(
    private val stage: Stage,
    private val permissions: Permissions,
    private val rounds: Int = MAX_ROUNDS,
    private val trustDone: Boolean = true,
    /** The most characters of one tool result that the model is given. */
    private val maxResult: Int = MAX_RESULT,
    /** What was said before this request. */
    private val earlier: List<ChatMessage> = emptyList(),
) {

    @Volatile var stopped = false
        private set

    fun stop() {
        stopped = true
    }

    /** True when [step] may go on: automatic, or the person said yes now. */
    private fun allowed(step: Step): Boolean {
        if (stopped) return false
        if (step.free) return true
        if (permissions.automatic(step.kind)) return true
        val decision = stage.ask(step)
        if (stopped || decision == Decision.DENY) return false
        if (decision == Decision.ALWAYS) permissions.set(step.kind, true)
        return true
    }

    /** With [act] off only help pages can be read: every other action that comes back is dropped. */
    fun run(system: String, request: String, destination: String, act: Boolean = true, kind: ActionKind = ActionKind.SEND) {
        val send = Step(
            kind, "Send your request",
            "To $destination\nAfter each action, its result is sent too, and so are the help pages of the app that it opens." +
                "\n\n$request",
        ) { "" }
        if (!allowed(send)) {
            if (!stopped) stage.say("Nothing was sent.")
            return
        }
        val messages = arrayListOf(ChatMessage("system", system))
        messages.addAll(earlier)
        // The roles take turns, so a request that follows results joins them.
        val last = messages.last()
        if (last.role == "user") messages[messages.lastIndex] = ChatMessage("user", last.content + "\n\n" + request)
        else messages.add(ChatMessage("user", request))
        val results = StringBuilder()
        try {
            loop(messages, results, act)
        } finally {
            // What ran before a stop or an error is remembered too.
            if (results.isNotEmpty()) messages.add(ChatMessage("user", results.toString()))
            stage.remember(messages.drop(1))
        }
    }

    private fun loop(messages: MutableList<ChatMessage>, results: StringBuilder, act: Boolean) {
        val denied = HashSet<ToolCall>()
        val seen = HashMap<Pair<ToolCall, String>, Int>()
        var todo = ""
        var nudges = 0
        var shrunk = false
        var unreadable = 0
        var continuations = 0
        for (round in 1..rounds) {
            if (stopped) return
            stage.roundUsage(round, rounds, null)
            stage.working("Thinking")
            ChatMemory.fit(messages, ChatMemory.BUDGET, todo) { stage.summarize(it) }
            val answer = try {
                stage.model(messages.toList())
            } catch (e: IOException) {
                // A model with a smaller window than expected: make much more room and try once more.
                if (shrunk || !TOO_LONG.containsMatchIn(e.message.orEmpty())) throw e
                shrunk = true
                ChatMemory.fit(messages, ChatMemory.size(messages) / 3, todo) { stage.summarize(it) }
                stage.model(messages.toList())
            }
            if (stopped) return
            stage.roundUsage(round, rounds, answer.usage)
            val reply = Protocol.parse(answer.text, mend = !answer.cut)
            val thought = listOf(answer.thinking.trim(), reply.thinking.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
            if (thought.isNotEmpty()) stage.think(thought)
            if (reply.broken) {
                // Nothing of it runs: what was meant cannot be known.
                val problem = Protocol.problem(answer.text)
                if (++unreadable > 2) {
                    // The end of the reply is shown, so that a fault can be seen and reported.
                    val end = answer.text.takeLast(SHOWN_OF_BROKEN).replace("```", "'''")
                    return stage.say(
                        "The model's replies could not be read. Ask again, or try another model.\n\n" +
                            "Problem: $problem\n\nEnd of the last reply:\n```\n$end\n```",
                    )
                }
                stage.retrying(answer.cut)
                messages.add(ChatMessage("assistant", answer.text))
                val why = if (answer.cut) {
                    "Your reply was cut off before the JSON finished, so nothing ran. Send a shorter reply with fewer actions as one complete valid JSON object."
                } else {
                    "That was not valid JSON ($problem), so nothing ran. Send the whole reply again as one valid JSON object."
                }
                messages.add(ChatMessage("user", why))
                continue
            }
            unreadable = 0
            if (reply.say.isNotEmpty()) stage.say(reply.say)
            val calls = if (act) reply.calls else reply.calls.filter { it.tool == HELP_TOOL }
            if (answer.cut && calls.isEmpty()) {
                if (++continuations <= 2) {
                    stage.retrying(true)
                    messages.add(ChatMessage("assistant", answer.text))
                    messages.add(ChatMessage("user", "Your last reply was cut off before it finished. Continue where you left off and reply as one valid JSON object."))
                    continue
                }
                stage.say("The answer stopped early because the service ran out of room.")
                return
            }
            if (answer.cut) stage.say("The answer stopped early because the service ran out of room.")
            messages.add(ChatMessage("assistant", answer.text))
            if (calls.isEmpty()) {
                val late = stage.incoming()
                if (late.isNotEmpty()) {
                    messages.add(ChatMessage("user", late.joinToString("\n\n")))
                    continue
                }
                // A model that only says what it will do next is told to do it.
                if (act && !reply.done && denied.isEmpty() && UNFINISHED.containsMatchIn(todo) && ++nudges <= 2) {
                    messages.add(ChatMessage("user", "Your task list still has unfinished items. Do them now with actions. If you cannot, say why and set done to true."))
                    continue
                }
                return
            }
            // Another round is only worth its wait when the model has something to learn from this one.
            var finished = trustDone && reply.done && calls.none { it.tool in READING_TOOLS || it.tool.startsWith(AppTools.PLUGIN_PREFIX) || it.tool.startsWith(McpTool.PREFIX) }
            // Helpers asked for next to each other run at the same time; their results are taken in order.
            val ready = HashMap<Int, Ran>()
            for ((at, call) in calls.withIndex()) {
                if (stopped) return
                // Asking the person needs no permission card: answering is their say.
                if (call.tool == Questions.TOOL) {
                    finished = false
                    val asked = try {
                        Questions.check(call.questions)
                        stage.working("Waiting for your answers")
                        val answers = stage.questions(call.questions)
                        if (stopped) return
                        answered(call.questions, answers)
                    } catch (e: ToolError) {
                        "Not done: ${e.message}"
                    }
                    results.append(asked.take(MAX_RESULT)).append('\n')
                    // What follows was planned without knowing the answers.
                    break
                }
                if (call.tool == SubAgent.TOOL && at !in ready) ready.putAll(together(calls, at, denied))
                val ran = ready[at] ?: perform(call, denied) ?: return
                val refused = ran.refused
                val opened = ran.opened
                val ok = ran.ok
                val result = ran.result
                if (!ok) finished = false
                stage.did(call, result, ok)
                if (ok && call.tool == "todo_write") todo = call.arg("todos")
                val times = (seen[call to result] ?: 0) + 1
                seen[call to result] = times
                // A command says what went wrong at its end.
                var kept = if (call.tool == "run_command") result.takeLast(maxResult) else result.take(maxResult)
                if (result.length > maxResult) {
                    kept += "\n[Cut: ${result.length - maxResult} of ${result.length} characters are not shown." +
                        (if (call.tool == "read_file") " Call read_file with offset and limit to see the rest.]" else "]")
                }
                results.append(if (opened) Protocol.skill(kept) else Protocol.data("Result of ${call.tool}", kept)).append('\n')
                if (times >= 3) results.append("This exact action has given the same result $times times. Do something different, or say what blocks you.\n")
                // The actions after a refused one were planned as if it had happened, so they are dropped.
                if (refused) {
                    denied.add(call)
                    break
                }
            }
            val late = stage.incoming()
            if (finished && late.isEmpty()) return
            for (words in late) results.append(words).append('\n')
            messages.add(ChatMessage("user", results.toString(), stage.pendingImages()))
            results.clear()
            stage.remember(messages.drop(1))
        }
        if (!stopped) stage.say("I stopped after $rounds steps. Ask me again to go on.")
    }

    private class Ran(val result: String, val ok: Boolean, val refused: Boolean = false, val opened: Boolean = false)

    private fun guarded(work: () -> Ran): Ran = try {
        work()
    } catch (e: ToolError) {
        Ran("Not done: ${e.message}", false)
    } catch (e: Exception) {
        Ran("Failed: ${e.message ?: e.javaClass.simpleName}", false)
    }

    /** The step of [call] when it may run, or what to answer instead. */
    private fun prepare(call: ToolCall, denied: Set<ToolCall>): Pair<Step?, Ran?> {
        var step: Step? = null
        val instead = guarded {
            if (call.args.values.any { it.contains(ChatMemory.CLEARED) }) {
                throw ToolError("That text was cleared from memory. Read the file and give the real text.")
            }
            val planned = stage.plan(call)
            if (call in denied || !allowed(planned)) {
                Ran("The person denied this. It did not run.", false, refused = true)
            } else {
                step = planned
                Ran("", true)
            }
        }
        return if (step != null) step to null else null to instead
    }

    /** Null when the task was stopped before the action could run. */
    private fun perform(call: ToolCall, denied: Set<ToolCall>): Ran? {
        val (step, instead) = prepare(call, denied)
        if (step == null) return instead
        if (stopped) return null
        return guarded {
            stage.working(step.title)
            Ran(step.run(), true, opened = call.tool == AppTools.SKILL_TOOL)
        }
    }

    /** Asks about the helpers that start at [from] one by one, then runs the approved ones side by side. */
    private fun together(calls: List<ToolCall>, from: Int, denied: Set<ToolCall>): Map<Int, Ran> {
        val out = ConcurrentHashMap<Int, Ran>()
        val steps = ArrayList<Pair<Int, Step>>()
        var i = from
        while (i < calls.size && calls[i].tool == SubAgent.TOOL && !stopped) {
            val (step, instead) = prepare(calls[i], denied)
            if (step != null) steps.add(i to step)
            if (instead != null) {
                out[i] = instead
                if (instead.refused) break
            }
            i++
        }
        val gate = Semaphore(stage.helperLimit.coerceAtLeast(1))
        steps.map { (at, step) ->
            thread(name = "helper-$at") {
                gate.acquireUninterruptibly()
                try {
                    out[at] = if (stopped) Ran("Not done: stopped.", false) else guarded { Ran(step.run(), true) }
                } finally {
                    gate.release()
                }
            }
        }.forEach { it.join() }
        return out
    }

    /** The person's own words, so they are not marked as mere information. */
    private fun answered(questions: List<UserQuestion>, answers: List<String>?): String {
        if (answers == null) return "The questions were not answered."
        return "The person's answers:\n" + questions.indices.joinToString("\n") { i ->
            "${i + 1}. ${questions[i].text}\nAnswer: ${answers.getOrNull(i).orEmpty().ifEmpty { "(skipped)" }}"
        }
    }

    companion object {
        const val HELP_TOOL = "read_help"
        const val MAX_ROUNDS = 8
        private val READING_TOOLS = setOf(HELP_TOOL, AppTools.SKILL_TOOL, AgentPlan.TOOL, "read_screen", "read_file", "list_files", "run_command", "run_code", "search", "glob", "check_code", "web_search", "web_fetch", "job_output", SubAgent.TOOL) + WEB_TOOLS
        const val MAX_RESULT = 8_000
        private val UNFINISHED = Regex("(?m)^\\s*(?:[-*]\\s*)?\\[[ ~]]")
        private val TOO_LONG = Regex("(?i)context.{0,20}(length|window)|too long|maximum.{0,20}tokens|error 413")
        private const val SHOWN_OF_BROKEN = 600
    }
}
